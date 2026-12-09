package com.example.hotelbooking.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.example.hotelbooking.dto.accommodation.AccommodationDetailDTO;
import com.example.hotelbooking.dto.accommodation.AccommodationDetailDTO.AccommodationDetailDTOBuilder;
import com.example.hotelbooking.dto.accommodation.AccommodationInfoHostDTO;
import com.example.hotelbooking.dto.accommodation.AccommodationRequestDTO;
import com.example.hotelbooking.dto.accommodation.AccommodationSummaryDTO;
import com.example.hotelbooking.dto.roomtype.RoomTypeSummaryDTO;
import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.AccommodationTypeEnum;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.github.davidmoten.geo.GeoHash;
import com.example.hotelbooking.model.Location;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.util.AddressFormatUtil;

import jakarta.transaction.Transactional;

@Service
@Transactional
public class AccommodationService {

        private final AccommodationRepository accommodationRepository;
        private final UserRepository userRepository;
        private final UserAuthProviderRepository userAuthProviderRepository;
        private final LocationRepository locationRepository;
        private final FileUploadService fileUploadService;

        public AccommodationService(AccommodationRepository accommodationRepository, UserRepository userRepository,
                        LocationRepository locationRepository, UserAuthProviderRepository userAuthProviderRepository,
                        FileUploadService fileUploadService) {
                this.accommodationRepository = accommodationRepository;
                this.userRepository = userRepository;
                this.locationRepository = locationRepository;
                this.userAuthProviderRepository = userAuthProviderRepository;
                this.fileUploadService = fileUploadService;
        }

        public List<AccommodationSummaryDTO> getAllAccommodation(Pageable pageable, AccommodationTypeEnum type,
                        Long locationId, Boolean sortBy) {
                return getAllAccommodation(pageable, type, locationId, null, sortBy, false);
        }

        public List<AccommodationSummaryDTO> getAllAccommodation(Pageable pageable, AccommodationTypeEnum type,
                        Long locationId, Boolean sortBy, Boolean includeDeleted) {
                return getAllAccommodation(pageable, type, locationId, null, sortBy, includeDeleted);
        }

        public List<AccommodationSummaryDTO> getAllAccommodation(Pageable pageable, AccommodationTypeEnum type,
                        Long locationId, String province, Boolean sortBy, Boolean includeDeleted) {

                boolean incDel = includeDeleted != null && includeDeleted;
                String normalizedProvince = (province != null && !province.isBlank()) ? province.trim() : null;

                List<Accommodation> accommodations = (sortBy != null && sortBy)
                                ? accommodationRepository
                                                .findWithFiltersSortedByStar(
                                                                locationId,
                                                                normalizedProvince,
                                                                type, incDel, pageable)
                                                .getContent()
                                : accommodationRepository
                                                .findWithFilters(
                                                                pageable,
                                                                locationId,
                                                                normalizedProvince,
                                                                type, incDel)
                                                .getContent();

                return accommodations.stream().map(accommodation -> {

                        Double averageRating = 0.0;
                        Double minPricePerNight = Double.MAX_VALUE;
                        Double discountMinPricePerNight = Double.MAX_VALUE;
                        Double finalMinPrice = Double.MAX_VALUE;

                        if (accommodation.getRooms() != null) {
                                for (RoomType room : accommodation.getRooms()) {
                                        if (room.getIsDeleted()) {
                                                continue;
                                        }
                                        averageRating += room.getStar();

                                        Double roomPrice = room.getPrice();
                                        Double discount = room.getDiscount() != null ? room.getDiscount() : 0.0;

                                        Double finalPrice = roomPrice - (roomPrice * discount / 100);

                                        if (finalPrice < finalMinPrice) {
                                                minPricePerNight = roomPrice;
                                                discountMinPricePerNight = discount;
                                                finalMinPrice = finalPrice;
                                        }
                                }

                                averageRating = accommodation.getRooms().isEmpty() ? 0.0
                                                : averageRating / accommodation.getRooms().size();
                        } else {
                                minPricePerNight = 0.0;
                                discountMinPricePerNight = 0.0;
                        }

                        return AccommodationSummaryDTO.builder()
                                        .accommodationId(accommodation.getAccommodationId())
                                        .accommodationName(accommodation.getAccommodationName())
                                        .address(AddressFormatUtil.formatFullAddress(
                                                        accommodation.getAddress(),
                                                        accommodation.getCity()))
                                        .type(accommodation.getType())
                                        .image(resolveMediaUrl(accommodation.getImage()))
                                        .discountMinPricePerNight(discountMinPricePerNight == Double.MAX_VALUE ? 0.0
                                                        : discountMinPricePerNight)
                                        .averageRating(averageRating)
                                        .minPricePerNight(minPricePerNight == Double.MAX_VALUE ? 0.0 : minPricePerNight)
                                        .lat(accommodation.getLatitude())
                                        .lng(accommodation.getLongitude())
                                        .isDeleted(accommodation.getIsDeleted())
                                        .approvalStatus(accommodation.getApprovalStatus())
                                        .approvalReason(accommodation.getApprovalReason())
                                        .build();
                }).toList();
        }

        public List<AccommodationSummaryDTO> getAllByFavorite(Pageable pageable, String providerId) {

                UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("UserAuthProvider not found"));

                User user = authProvider.getUser();
                Long userId = user.getId();

                List<Accommodation> accommodations = accommodationRepository
                                .findByIsDeletedFalseAndFavoritedByUsers_id(pageable, userId).toList();

                return accommodations.stream().map(accommodation -> {

                        Double averageRating = 0.0;
                        Double minPricePerNight = Double.MAX_VALUE;

                        for (RoomType room : accommodation.getRooms()) {
                                if (room.getIsDeleted()) {
                                        continue;
                                }
                                averageRating += room.getStar();
                                if (room.getPrice() < minPricePerNight) {
                                        minPricePerNight = room.getPrice();
                                }
                        }

                        averageRating = accommodation.getRooms().isEmpty() ? 0.0
                                        : averageRating / accommodation.getRooms().size();

                        return AccommodationSummaryDTO.builder()
                                        .accommodationId(accommodation.getAccommodationId())
                                        .accommodationName(accommodation.getAccommodationName())
                                        .address(AddressFormatUtil.formatFullAddress(
                                                        accommodation.getAddress(),
                                                        accommodation.getCity()))
                                        .type(accommodation.getType())
                                        .image(resolveMediaUrl(accommodation.getImage()))
                                        .averageRating(averageRating)
                                        .minPricePerNight(minPricePerNight == Double.MAX_VALUE ? 0.0 : minPricePerNight)
                                        .build();
                }).toList();
        }

        @org.springframework.cache.annotation.Cacheable(value = com.example.hotelbooking.config.RedisConfig.CACHE_ACCOMMODATION_DETAIL, key = "#accommodationId", condition = "#providerId == null")
        public AccommodationDetailDTO getAccommodationById(String providerId, Long accommodationId) {
                User user = null;
                if (providerId != null && !providerId.isBlank()) {
                        UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                        .orElse(null);
                        if (authProvider != null) {
                                user = authProvider.getUser();
                        }
                }

                Accommodation accommodation = accommodationRepository.findById(accommodationId)
                                .orElseThrow(() -> new NotFoundException("Accommodation not found"));

                if (Boolean.TRUE.equals(accommodation.getIsDeleted())
                                && (user == null || user.getRole() != UserRoleEnum.ROLE_ADMIN)) {
                        throw new NotFoundException("Accommodation not found");
                }

                return convertToDetailDTO(accommodation, user);
        }

        public AccommodationDetailDTO createAccommodation(AccommodationRequestDTO accommodationRequestDTO) {
                Accommodation accommodation = new Accommodation();

                accommodation.setAccommodationName(accommodationRequestDTO.getAccommodationName());
                accommodation.setDescription(accommodationRequestDTO.getDescription());
                accommodation.setAddress(accommodationRequestDTO.getAddress());
                accommodation.setImage(accommodationRequestDTO.getImage());
                accommodation.setType(accommodationRequestDTO.getType());

                Location location = locationRepository.findById(accommodationRequestDTO.getLocationId())
                                .orElseThrow(() -> new NotFoundException("Location not found"));
                accommodation.setLocation(location);

                // Gán district từ DTO hoặc fallback sang Location
                if (accommodationRequestDTO.getDistrict() != null && !accommodationRequestDTO.getDistrict().isBlank()) {
                        accommodation.setDistrict(accommodationRequestDTO.getDistrict());
                } else {
                        accommodation.setDistrict(location.getDistrictName());
                }

                // Gán city từ DTO hoặc fallback sang Location
                if (accommodationRequestDTO.getCity() != null && !accommodationRequestDTO.getCity().isBlank()) {
                        accommodation.setCity(accommodationRequestDTO.getCity());
                } else {
                        accommodation.setCity(location.getProvinceName());
                }

                // Xử lý tọa độ với fallback từ Location
                Double lat = accommodationRequestDTO.getLatitude() != null ? accommodationRequestDTO.getLatitude()
                                : location.getLatitude();
                Double lng = accommodationRequestDTO.getLongitude() != null ? accommodationRequestDTO.getLongitude()
                                : location.getLongitude();
                accommodation.setLatitude(lat);
                accommodation.setLongitude(lng);

                if (lat != null && lng != null) {
                        String geoHash = GeoHash.encodeHash(lat, lng, 12);
                        accommodation.setGeohash(geoHash);
                } else if (location.getGeoHash() != null) {
                        accommodation.setGeohash(location.getGeoHash());
                }

                accommodationRepository.save(accommodation);
                if (accommodation.getImage() != null && !accommodation.getImage().isBlank()) {
                        fileUploadService.markAttached(accommodation.getImage(), "ACCOMMODATION", accommodation.getAccommodationId());
                }

                return convertToDetailDTO(accommodation);
        }

        public static final boolean ALLOW_DELETE_ACCOMMODATION_WITH_BOOKING = false;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private com.example.hotelbooking.repository.BookingRepository bookingRepository;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private AuditLogService auditLogService;

        @org.springframework.cache.annotation.CacheEvict(value = com.example.hotelbooking.config.RedisConfig.CACHE_ACCOMMODATION_DETAIL, key = "#accommodationId")
        public AccommodationDetailDTO deleteAccommodation(Long accommodationId) {
                Accommodation accommodation = accommodationRepository.findById(accommodationId)
                                .orElseThrow(() -> new NotFoundException("Accommodation not found"));

                if (!ALLOW_DELETE_ACCOMMODATION_WITH_BOOKING
                                && bookingRepository != null
                                && bookingRepository.existsActiveBookingByAccommodationId(accommodationId)) {
                        throw new com.example.hotelbooking.exception.ConflictException(
                                        "DELETE_CONFLICT_LINKED_DATA",
                                        "Không thể xóa cơ sở lưu trú đang có đơn đặt phòng hoạt động (WAITING_FOR_PAYMENT / CONFIRMED / CHECKED_IN).");
                }

                accommodation.setIsDeleted(true);
                accommodation.setDeletedAt(java.time.LocalDateTime.now(
                                com.example.hotelbooking.util.BookingPolicyConstants.SYSTEM_ZONE_ID));
                accommodationRepository.save(accommodation);
                if (accommodation.getImage() != null && !accommodation.getImage().isBlank()) {
                        fileUploadService.markAttached(accommodation.getImage(), "ACCOMMODATION", accommodation.getAccommodationId());
                }
                if (auditLogService != null) {
                        auditLogService.record(null, "ADMIN_OR_MANAGER", "SOFT_DELETE_ACCOMMODATION",
                                        "ACCOMMODATION", String.valueOf(accommodationId),
                                        java.util.Map.of("isDeleted", false),
                                        java.util.Map.of("isDeleted", true, "deletedAt", String.valueOf(accommodation.getDeletedAt())));
                }

                return convertToDetailDTO(accommodation);
        }

        @org.springframework.cache.annotation.CacheEvict(value = com.example.hotelbooking.config.RedisConfig.CACHE_ACCOMMODATION_DETAIL, key = "#accommodationId")
        public AccommodationDetailDTO restoreAccommodation(Long accommodationId) {
                Accommodation accommodation = accommodationRepository.findById(accommodationId)
                                .orElseThrow(() -> new NotFoundException("Accommodation not found"));

                accommodation.setIsDeleted(false);
                accommodation.setDeletedAt(null);
                accommodation.setDeletedBy(null);
                accommodationRepository.save(accommodation);
                if (accommodation.getImage() != null && !accommodation.getImage().isBlank()) {
                        fileUploadService.markAttached(accommodation.getImage(), "ACCOMMODATION", accommodation.getAccommodationId());
                }
                if (auditLogService != null) {
                        auditLogService.record(null, "ADMIN_OR_MANAGER", "RESTORE_ACCOMMODATION",
                                        "ACCOMMODATION", String.valueOf(accommodationId),
                                        java.util.Map.of("isDeleted", true),
                                        java.util.Map.of("isDeleted", false));
                }

                return convertToDetailDTO(accommodation);
        }

        public AccommodationDetailDTO updateAccommodation(Long accommodationId,
                        AccommodationRequestDTO accommodationRequestDTO) {
                return updateAccommodation(null, accommodationId, accommodationRequestDTO);
        }

        @org.springframework.cache.annotation.CacheEvict(value = com.example.hotelbooking.config.RedisConfig.CACHE_ACCOMMODATION_DETAIL, key = "#accommodationId")
        public AccommodationDetailDTO updateAccommodation(String providerId, Long accommodationId,
                        AccommodationRequestDTO accommodationRequestDTO) {
                Accommodation accommodation = accommodationRepository.findById(accommodationId)
                                .orElseThrow(() -> new NotFoundException("Accommodation not found"));

                // Nếu request từ Host, kiểm tra quyền sở hữu khách sạn
                if (providerId != null && !providerId.isBlank()) {
                        UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                        .orElseThrow(() -> new NotFoundException("UserAuthProvider not found"));
                        ensureHostHasAccommodation(authProvider, accommodationId);
                }

                accommodation.setAccommodationName(accommodationRequestDTO.getAccommodationName());
                accommodation.setDescription(accommodationRequestDTO.getDescription());
                accommodation.setAddress(accommodationRequestDTO.getAddress());

                Location location = locationRepository.findById(accommodationRequestDTO.getLocationId())
                                .orElseThrow(() -> new NotFoundException("Location not found"));
                accommodation.setLocation(location);

                // Gán district từ DTO hoặc fallback sang Location
                if (accommodationRequestDTO.getDistrict() != null && !accommodationRequestDTO.getDistrict().isBlank()) {
                        accommodation.setDistrict(accommodationRequestDTO.getDistrict());
                } else {
                        accommodation.setDistrict(location.getDistrictName());
                }

                // Gán city từ DTO hoặc fallback sang Location
                if (accommodationRequestDTO.getCity() != null && !accommodationRequestDTO.getCity().isBlank()) {
                        accommodation.setCity(accommodationRequestDTO.getCity());
                } else {
                        accommodation.setCity(location.getProvinceName());
                }

                // Xử lý tọa độ với fallback từ Location
                Double lat = accommodationRequestDTO.getLatitude() != null ? accommodationRequestDTO.getLatitude()
                                : location.getLatitude();
                Double lng = accommodationRequestDTO.getLongitude() != null ? accommodationRequestDTO.getLongitude()
                                : location.getLongitude();
                accommodation.setLatitude(lat);
                accommodation.setLongitude(lng);

                if (lat != null && lng != null) {
                        String geoHash = GeoHash.encodeHash(lat, lng, 12);
                        accommodation.setGeohash(geoHash);
                } else if (location.getGeoHash() != null) {
                        accommodation.setGeohash(location.getGeoHash());
                }

                if (accommodationRequestDTO.getImage() != null && !accommodationRequestDTO.getImage().isBlank()) {
                        String oldImage = accommodation.getImage();
                        if (oldImage != null && !oldImage.equals(accommodationRequestDTO.getImage())) {
                                fileUploadService.markPendingDelete(oldImage);
                        }
                        accommodation.setImage(accommodationRequestDTO.getImage());
                        fileUploadService.markAttached(accommodationRequestDTO.getImage(), "ACCOMMODATION", accommodation.getAccommodationId());
                }

                accommodation.setType(accommodationRequestDTO.getType());

                accommodationRepository.save(accommodation);

                return convertToDetailDTO(accommodation, null);
        }

        private void ensureHostHasAccommodation(UserAuthProvider userAuthProvider, Long accommodationId) {
                AccommodationAccessValidator.requireActiveManager(userAuthProvider, accommodationId);
        }

        private String resolveMediaUrl(String raw) {
                if (raw == null || raw.isBlank()) {
                        return null;
                }
                String resolved = fileUploadService.resolvePublicUrl(raw);
                return resolved != null ? resolved : raw;
        }

        private AccommodationDetailDTO convertToDetailDTO(Accommodation accommodation) {
                return convertToDetailDTO(accommodation, null);
        }

        private AccommodationDetailDTO convertToDetailDTO(Accommodation accommodation, User user) {

                Boolean isFavorite = false;

                if (user != null) {
                        List<User> favoritedByUsers = accommodation.getFavoritedByUsers();
                        isFavorite = favoritedByUsers != null && favoritedByUsers.contains(user);
                }

                AccommodationDetailDTOBuilder builder = AccommodationDetailDTO
                                .builder()
                                .accommodationId(accommodation.getAccommodationId())
                                .accommodationName(accommodation.getAccommodationName())
                                .description(accommodation.getDescription())
                                .address(accommodation.getAddress())
                                .city(accommodation.getCity())
                                .latitude(accommodation.getLatitude())
                                .longitude(accommodation.getLongitude())
                                .image(resolveMediaUrl(accommodation.getImage()))
                                .type(accommodation.getType())
                                .isFavorite(isFavorite)
                                .isDeleted(accommodation.getIsDeleted())
                                .locationId(accommodation.getLocation() != null
                                                ? accommodation.getLocation().getLocationId()
                                                : null);

                Double starRating = 0.0;
                List<RoomTypeSummaryDTO> roomTypeSummaries = new ArrayList<>();
                List<RoomType> rooms = accommodation.getRooms();

                if (rooms != null && !rooms.isEmpty()) {
                        double totalStars = 0.0;
                        for (RoomType room : rooms) {
                                if (room.getIsDeleted()) {
                                        continue;
                                }
                                roomTypeSummaries.add(RoomTypeSummaryDTO.builder()
                                                .roomtypeId(room.getRoomtypeId())
                                                .name(room.getName())
                                                .star(room.getStar())
                                                .price(room.getPrice())
                                                .image(room.getImage())
                                                .discount(room.getDiscount())
                                                .address(AddressFormatUtil.formatFullAddress(
                                                                accommodation.getAddress(),
                                                                accommodation.getCity()))
                                                .status(room.getStatus())
                                                .isDeleted(room.getIsDeleted())
                                                .build());

                                totalStars += room.getStar();
                        }
                        starRating = totalStars / rooms.size();
                }

                builder
                                .roomTypes(roomTypeSummaries)
                                .starRating(starRating)
                                .isFavorite(isFavorite);

                return builder.build();
        }

        @Transactional
        public AccommodationDetailDTO updateFavoriteAccommodation(String providerId, Long accommodationId,
                        Boolean isFavorite) {
                Accommodation accommodation = accommodationRepository.findById(accommodationId)
                                .orElseThrow(() -> new NotFoundException("Accommodation not found"));

                UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("UserAuthProvider not found"));

                User user = authProvider.getUser();

                List<User> favoritedByUsers = accommodation.getFavoritedByUsers();
                if (favoritedByUsers == null) {
                        favoritedByUsers = new ArrayList<>();
                }

                if (isFavorite) {
                        if (!favoritedByUsers.contains(user)) {
                                favoritedByUsers.add(user);
                        }
                } else {
                        favoritedByUsers.remove(user);
                }

                accommodation.setFavoritedByUsers(favoritedByUsers);
                accommodationRepository.save(accommodation);

                return convertToDetailDTO(accommodation, user);
        }

        public List<AccommodationSummaryDTO> findNearbyAccommodations(double latitude, double longitude,
                        Integer precision, String type) {

                int safePrecision = (precision == null || precision < 1 || precision > 12) ? 5 : precision;
                String prefix = GeoHash.encodeHash(latitude, longitude, safePrecision);
                List<String> prefixes = new ArrayList<>();
                prefixes.add(prefix);
                prefixes.addAll(GeoHash.neighbours(prefix));

                List<Accommodation> nearbyAccommodations;

                if (type != null && !type.isEmpty()) {
                        try {
                                AccommodationTypeEnum typeEnum = AccommodationTypeEnum.valueOf(type.toUpperCase());
                                nearbyAccommodations = accommodationRepository.findNearbyInPrefixesWithType(
                                                prefixes, safePrecision, typeEnum);
                        } catch (IllegalArgumentException e) {
                                nearbyAccommodations = accommodationRepository.findNearbyInPrefixes(
                                                prefixes, safePrecision);
                        }
                } else {
                        nearbyAccommodations = accommodationRepository.findNearbyInPrefixes(prefixes, safePrecision);
                }

                return nearbyAccommodations.stream()
                                .map(this::convertToSummaryDTO)
                                .toList();
        }

        private AccommodationSummaryDTO convertToSummaryDTO(Accommodation accommodation) {

                Double averageRating = 0.0;
                Double minPricePerNight = Double.MAX_VALUE;
                Double discountMinPricePerNight = Double.MAX_VALUE;
                Double finalMinPrice = Double.MAX_VALUE;

                if (accommodation.getRooms() != null) {
                        for (RoomType room : accommodation.getRooms()) {
                                if (room.getIsDeleted()) {
                                        continue;
                                }
                                averageRating += room.getStar();

                                Double roomPrice = room.getPrice();
                                Double discount = room.getDiscount() != null ? room.getDiscount() : 0.0;

                                Double finalPrice = roomPrice - (roomPrice * discount / 100);

                                if (finalPrice < finalMinPrice) {
                                        minPricePerNight = roomPrice;
                                        discountMinPricePerNight = discount;
                                        finalMinPrice = finalPrice;
                                }
                        }

                        averageRating = accommodation.getRooms().isEmpty() ? 0.0
                                        : averageRating / accommodation.getRooms().size();
                } else {
                        minPricePerNight = 0.0;
                        discountMinPricePerNight = 0.0;
                }

                return AccommodationSummaryDTO.builder()
                                .accommodationId(accommodation.getAccommodationId())
                                .accommodationName(accommodation.getAccommodationName())
                                .address(AddressFormatUtil.formatFullAddress(
                                                accommodation.getAddress(),
                                                accommodation.getCity()))
                                .type(accommodation.getType())
                                .image(resolveMediaUrl(accommodation.getImage()))
                                .averageRating(averageRating)
                                .minPricePerNight(minPricePerNight == Double.MAX_VALUE ? 0.0 : minPricePerNight)
                                .discountMinPricePerNight(discountMinPricePerNight == Double.MAX_VALUE ? 0.0
                                                : discountMinPricePerNight)
                                .lat(accommodation.getLatitude())
                                .lng(accommodation.getLongitude())
                                .isDeleted(accommodation.getIsDeleted())
                                .approvalStatus(accommodation.getApprovalStatus())
                                .approvalReason(accommodation.getApprovalReason())
                                .build();
        }

        private AccommodationInfoHostDTO convertToInfoHostDTO(Accommodation accommodation,
                        AccommodationStaffRoleEnum staffRole) {
                return AccommodationInfoHostDTO.builder()
                                .accommodationId(accommodation.getAccommodationId())
                                .accommodationName(accommodation.getAccommodationName())
                                .address(AddressFormatUtil.formatFullAddress(
                                                accommodation.getAddress(),
                                                accommodation.getCity()))
                                .type(accommodation.getType())
                                .staffRole(staffRole)
                                .image(resolveMediaUrl(accommodation.getImage()))
                                .lat(accommodation.getLatitude())
                                .lng(accommodation.getLongitude())
                                .isDeleted(accommodation.getIsDeleted())
                                .approvalStatus(accommodation.getApprovalStatus())
                                .approvalReason(accommodation.getApprovalReason())
                                .build();
        }

        public List<AccommodationSummaryDTO> searchAccommodations(String keyword, Pageable pageable) {
                List<Accommodation> accommodations = accommodationRepository
                                .searchByKeyword(keyword, pageable).toList();

                return accommodations.stream()
                                .map(this::convertToSummaryDTO)
                                .toList();
        }

        public List<AccommodationInfoHostDTO> getMyAccommodations(String providerId) {
                UserAuthProvider authProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                                .orElseThrow(() -> new NotFoundException("UserAuthProvider not found"));

                User user = authProvider.getUser();
                if (user.getAccommodationStaffs() == null || user.getAccommodationStaffs().isEmpty()) {
                        return List.of();
                }

                return user.getAccommodationStaffs().stream()
                                .filter(AccommodationAccessValidator::isActiveStaffAssignment)
                                .map(staff -> convertToInfoHostDTO(staff.getAccommodation(), staff.getRole()))
                                .collect(Collectors.toList());
        }
}

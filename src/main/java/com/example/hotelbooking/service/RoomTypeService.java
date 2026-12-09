package com.example.hotelbooking.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.example.hotelbooking.dto.room.RoomRequestDTO;
import com.example.hotelbooking.dto.room.RoomSummaryDTO;
import com.example.hotelbooking.dto.room.UpdateRoomDTO;
import com.example.hotelbooking.dto.roomtype.RoomTypeDetailDTO;
import com.example.hotelbooking.dto.roomtype.RoomTypeRequestDTO;
import com.example.hotelbooking.dto.roomtype.RoomTypeSummaryDTO;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.exception.AccessDeniedException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.AccommodationAccessValidator;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.util.AddressFormatUtil;

import jakarta.transaction.Transactional;

@Service
@Transactional
public class RoomTypeService {

    private final RoomTypeRepository roomTypeRepository;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final AccommodationRepository accommodationRepository;
    private final FileUploadService fileUploadService;

    public RoomTypeService(RoomTypeRepository roomTypeRepository,
            UserAuthProviderRepository userAuthProviderRepository,
            AccommodationRepository accommodationRepository,
            FileUploadService fileUploadService) {
        this.roomTypeRepository = roomTypeRepository;
        this.userAuthProviderRepository = userAuthProviderRepository;
        this.accommodationRepository = accommodationRepository;
        this.fileUploadService = fileUploadService;
    }

    @org.springframework.cache.annotation.Cacheable(value = com.example.hotelbooking.config.RedisConfig.CACHE_ROOM_TYPE_DETAIL, key = "#roomTypeId")
    public RoomTypeDetailDTO getRoomTypeById(Long roomTypeId) {
        RoomType roomType = roomTypeRepository.findById(roomTypeId)
                .orElseThrow(() -> new NotFoundException("Room type not found with id: " + roomTypeId));
        if (Boolean.TRUE.equals(roomType.getIsDeleted())) {
            throw new NotFoundException("Room type not found with id: " + roomTypeId);
        }

        return mapToRoomTypeDetailDTO(roomType);
    }

    public List<RoomTypeSummaryDTO> getAllRoomTypes(
            Long locationId,
            LocalDate checkInDate,
            LocalDate checkOutDate,
            Integer capacity,
            Integer bedroom,
            Pageable pageable) {

        LocalDateTime checkInAt = checkInDate != null ? checkInDate.atTime(14, 0, 0) : null;
        LocalDateTime checkOutAt = checkOutDate != null ? checkOutDate.atTime(12, 0, 0) : null;

        List<RoomType> roomTypes = roomTypeRepository.findAvailableRoomTypes(
                locationId,
                normalizePositiveInteger(capacity),
                normalizePositiveInteger(bedroom),
                checkInAt,
                checkOutAt,
                pageable).toList();

        return roomTypes.stream().map(this::mapToRoomTypeSummaryDTO).toList();
    }

    private Integer normalizePositiveInteger(Integer value) {
        return value != null && value > 0 ? value : null;
    }

    @Transactional
    public RoomTypeDetailDTO createRoomType(String providerId, RoomTypeRequestDTO roomTypeRequestDTO) {
        if (roomTypeRequestDTO.getAccommodationId() == null) {
            throw new IllegalArgumentException("Accommodation id is required to create a room type.");
        }

        Long accommodationId = roomTypeRequestDTO.getAccommodationId();

        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        ensureHostHasAccommodation(userAuthProvider, accommodationId);

        Accommodation accommodation = getAccommodation(accommodationId);

        RoomType roomType = new RoomType();
        roomType.setName(roomTypeRequestDTO.getName());
        roomType.setStatus(roomTypeRequestDTO.getStatus() != null ? roomTypeRequestDTO.getStatus() : StatusEnum.ACTIVE);
        roomType.setStar(0);
        roomType.setPrice(roomTypeRequestDTO.getPrice());
        roomType.setDiscount(roomTypeRequestDTO.getDiscount());

        if (roomTypeRequestDTO.getImage() != null && !roomTypeRequestDTO.getImage().isBlank()) {
            roomType.setImage(roomTypeRequestDTO.getImage());
        }

        if (roomTypeRequestDTO.getImagesPreview() != null) {
            if (roomTypeRequestDTO.getImagesPreview().size() > com.example.hotelbooking.storage.FileValidationUtil.MAX_ROOM_TYPE_PREVIEW_IMAGES) {
                throw new com.example.hotelbooking.exception.BadRequestException("INVALID_FILE_FORMAT",
                        "Mỗi loại phòng chỉ được tối đa 8 ảnh xem trước.");
            }
            roomType.setImagesPreview(roomTypeRequestDTO.getImagesPreview());
        }
        roomType.setDescription(roomTypeRequestDTO.getDescription());
        roomType.setCapacity(roomTypeRequestDTO.getCapacity());
        roomType.setBedroom(roomTypeRequestDTO.getBedroom());
        roomType.setAmenities(roomTypeRequestDTO.getAmenities());
        roomType.setAccommodation(accommodation);

        RoomType savedRoomType = roomTypeRepository.save(roomType);
        if (savedRoomType.getImage() != null) {
            fileUploadService.markAttached(savedRoomType.getImage(), "ROOM_TYPE", savedRoomType.getRoomtypeId());
        }
        if (savedRoomType.getImagesPreview() != null) {
            savedRoomType.getImagesPreview().forEach(img ->
                    fileUploadService.markAttached(img, "ROOM_TYPE", savedRoomType.getRoomtypeId()));
        }
        return mapToRoomTypeDetailDTO(savedRoomType);
    }

    public static final boolean ALLOW_DELETE_ROOMTYPE_WITH_ACTIVE_BOOKING = false;
    public static final boolean ALLOW_DELETE_ROOM_WITH_ACTIVE_BOOKING = false;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.hotelbooking.repository.BookingRepository bookingRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AuditLogService auditLogService;

    @Transactional
    @org.springframework.cache.annotation.CacheEvict(value = com.example.hotelbooking.config.RedisConfig.CACHE_ROOM_TYPE_DETAIL, key = "#roomTypeId")
    public RoomTypeDetailDTO deleteRoomType(String providerId, Long roomTypeId) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        if (!ALLOW_DELETE_ROOMTYPE_WITH_ACTIVE_BOOKING
                && bookingRepository != null
                && bookingRepository.existsActiveBookingByRoomTypeId(roomTypeId)) {
            throw new com.example.hotelbooking.exception.ConflictException(
                    "DELETE_CONFLICT_LINKED_DATA",
                    "Không thể xóa loại phòng đang có đơn đặt phòng hoạt động.");
        }

        Long actorId = userAuthProvider.getUser() != null ? userAuthProvider.getUser().getId() : null;
        String actorRole = (userAuthProvider.getUser() != null && userAuthProvider.getUser().getRole() != null)
                ? userAuthProvider.getUser().getRole().name() : null;

        roomType.setIsDeleted(true);
        roomType.setDeletedAt(java.time.LocalDateTime.now(
                com.example.hotelbooking.util.BookingPolicyConstants.SYSTEM_ZONE_ID));
        roomType.setDeletedBy(actorId);
        roomTypeRepository.save(roomType);

        if (auditLogService != null) {
            auditLogService.record(actorId, actorRole, "SOFT_DELETE_ROOM_TYPE",
                    "ROOM_TYPE", String.valueOf(roomTypeId),
                    java.util.Map.of("isDeleted", false),
                    java.util.Map.of("isDeleted", true, "deletedBy", String.valueOf(actorId)));
        }

        return mapToRoomTypeDetailDTO(roomType);
    }

    @Transactional
    @org.springframework.cache.annotation.CacheEvict(value = com.example.hotelbooking.config.RedisConfig.CACHE_ROOM_TYPE_DETAIL, key = "#roomTypeId")
    public RoomTypeDetailDTO restoreRoomType(String providerId, Long roomTypeId) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        roomType.setIsDeleted(false);
        roomType.setDeletedAt(null);
        roomType.setDeletedBy(null);
        roomTypeRepository.save(roomType);

        return mapToRoomTypeDetailDTO(roomType);
    }

    @Transactional
    @org.springframework.cache.annotation.CacheEvict(value = com.example.hotelbooking.config.RedisConfig.CACHE_ROOM_TYPE_DETAIL, key = "#roomTypeId")
    public RoomTypeDetailDTO updateRoomType(String providerId, Long roomTypeId,
            RoomTypeRequestDTO roomTypeRequestDTO) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        roomType.setName(roomTypeRequestDTO.getName());
        roomType.setPrice(roomTypeRequestDTO.getPrice());
        roomType.setDiscount(roomTypeRequestDTO.getDiscount());
        roomType.setDescription(roomTypeRequestDTO.getDescription());
        roomType.setCapacity(roomTypeRequestDTO.getCapacity());
        roomType.setBedroom(roomTypeRequestDTO.getBedroom());

        if (roomTypeRequestDTO.getImage() != null && !roomTypeRequestDTO.getImage().isBlank()) {
            if (roomType.getImage() != null && !roomType.getImage().equals(roomTypeRequestDTO.getImage())) {
                fileUploadService.markPendingDelete(roomType.getImage());
            }
            roomType.setImage(roomTypeRequestDTO.getImage());
            fileUploadService.markAttached(roomTypeRequestDTO.getImage(), "ROOM_TYPE", roomType.getRoomtypeId());
        }

        if (roomTypeRequestDTO.getImagesPreview() != null) {
            List<String> newPreview = roomTypeRequestDTO.getImagesPreview();
            if (newPreview.size() > com.example.hotelbooking.storage.FileValidationUtil.MAX_ROOM_TYPE_PREVIEW_IMAGES) {
                throw new com.example.hotelbooking.exception.BadRequestException("INVALID_FILE_FORMAT",
                        "Mỗi loại phòng chỉ được tối đa 8 ảnh xem trước.");
            }
            if (roomType.getImagesPreview() != null) {
                roomType.getImagesPreview().stream()
                        .filter(oldImg -> !newPreview.contains(oldImg))
                        .forEach(fileUploadService::markPendingDelete);
            }
            newPreview.forEach(img -> fileUploadService.markAttached(img, "ROOM_TYPE", roomType.getRoomtypeId()));
            roomType.setImagesPreview(newPreview);
        }

        if (roomTypeRequestDTO.getStatus() != null) {
            roomType.setStatus(roomTypeRequestDTO.getStatus());
        }

        roomType.setAmenities(roomTypeRequestDTO.getAmenities());

        RoomType updatedRoomType = roomTypeRepository.save(roomType);
        return mapToRoomTypeDetailDTO(updatedRoomType);
    }

    @Transactional
    public RoomTypeDetailDTO updateRoomTypeStatus(String providerId, Long roomTypeId, StatusEnum status) {
        if (status == null) {
            throw new IllegalArgumentException("Trạng thái (status) không được để trống.");
        }
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        roomType.setStatus(status);
        RoomType updatedRoomType = roomTypeRepository.save(roomType);
        return mapToRoomTypeDetailDTO(updatedRoomType);
    }

    @Transactional
    public RoomTypeDetailDTO patchRoomType(String providerId, Long roomTypeId, Double price, Double discount) {
        if (price != null && price <= 0) {
            throw new com.example.hotelbooking.exception.BadRequestException("VALIDATION_ERROR",
                    "Giá phòng phải lớn hơn 0.");
        }
        if (discount != null && (discount < 0.0 || discount > 100.0)) {
            throw new com.example.hotelbooking.exception.BadRequestException("VALIDATION_ERROR",
                    "Phần trăm giảm giá (discountPercent) phải nằm trong khoảng 0 đến 100.");
        }
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        roomType.setPrice(price != null ? price : roomType.getPrice());
        roomType.setDiscount(discount != null ? discount : roomType.getDiscount());

        RoomType updatedRoomType = roomTypeRepository.save(roomType);
        return mapToRoomTypeDetailDTO(updatedRoomType);
    }

    @Transactional
    public List<RoomSummaryDTO> addRoomsToRoomType(String providerId, Long roomTypeId,
            RoomRequestDTO roomRequestDTO) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        List<Room> existingRooms = roomRequestDTO.getRoomNumbers().stream().map(r -> {
            Room room = new Room();
            room.setName(r);
            room.setRoomType(roomType);
            room.setStatus(StatusEnum.ACTIVE);
            return room;
        }).toList();
        roomType.getRooms().addAll(existingRooms);

        roomTypeRepository.save(roomType);

        return roomType.getRooms().stream().map(this::mapToRoomSummaryDTO).toList();
    }

    @Transactional
    public List<RoomSummaryDTO> deleteRoomsFromRoomType(String providerId, Long roomTypeId, List<Long> roomIds) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        if (!ALLOW_DELETE_ROOM_WITH_ACTIVE_BOOKING
                && bookingRepository != null
                && roomIds != null && !roomIds.isEmpty()
                && bookingRepository.existsActiveBookingByRoomIds(roomIds)) {
            throw new com.example.hotelbooking.exception.ConflictException(
                    "DELETE_CONFLICT_LINKED_DATA",
                    "Không thể xóa phòng vật lý đang có đơn đặt phòng hoạt động.");
        }

        Long actorId = userAuthProvider.getUser() != null ? userAuthProvider.getUser().getId() : null;
        String actorRole = (userAuthProvider.getUser() != null && userAuthProvider.getUser().getRole() != null)
                ? userAuthProvider.getUser().getRole().name() : null;
        java.time.LocalDateTime now = java.time.LocalDateTime.now(
                com.example.hotelbooking.util.BookingPolicyConstants.SYSTEM_ZONE_ID);

        roomType.getRooms().forEach(e -> {
            if (roomIds.contains(e.getRoomId())) {
                e.setIsDeleted(true);
                e.setDeletedAt(now);
                e.setDeletedBy(actorId);
            }
        });

        roomTypeRepository.save(roomType);

        if (auditLogService != null) {
            auditLogService.record(actorId, actorRole, "SOFT_DELETE_ROOMS",
                    "ROOM", String.valueOf(roomIds),
                    java.util.Map.of("roomTypeId", roomTypeId, "isDeleted", false),
                    java.util.Map.of("roomTypeId", roomTypeId, "deletedRoomIds", roomIds));
        }

        return roomType.getRooms().stream().map(this::mapToRoomSummaryDTO).toList();
    }

    @Transactional
    public RoomSummaryDTO updateRoom(String providerId, Long roomTypeId, Long roomId,
            UpdateRoomDTO updateRoomDTO) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        Room room = roomType.getRooms().stream()
                .filter(r -> r.getRoomId().equals(roomId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "Room not found with id: " + roomId + " in room type: " + roomTypeId));

        String newRoomNumber = updateRoomDTO.getRoomNumber() != null ? updateRoomDTO.getRoomNumber().trim() : null;
        if (newRoomNumber != null && !newRoomNumber.isBlank()) {
            boolean duplicate = roomType.getRooms().stream()
                    .anyMatch(r -> !r.getRoomId().equals(roomId) &&
                            Boolean.FALSE.equals(r.getIsDeleted()) &&
                            newRoomNumber.equalsIgnoreCase(r.getName()));
            if (duplicate) {
                throw new ConflictException("Số phòng '" + newRoomNumber + "' đã tồn tại trong loại phòng này");
            }
            room.setName(newRoomNumber);
        }

        if (updateRoomDTO.getStatus() != null) {
            room.setStatus(updateRoomDTO.getStatus());
        }

        roomTypeRepository.save(roomType);

        return mapToRoomSummaryDTO(room);
    }

    public List<RoomSummaryDTO> getRoomsByRoomType(Long roomTypeId) {
        return getRoomsByRoomType(roomTypeId, false);
    }

    public List<RoomSummaryDTO> getRoomsByRoomType(CustomUserDetails principal, Long roomTypeId, Boolean isDeleted) {
        RoomType roomType = roomTypeRepository.findById(roomTypeId)
                .orElseThrow(() -> new NotFoundException("Room type not found with id: " + roomTypeId));

        boolean filterDeleted = Boolean.TRUE.equals(isDeleted);
        if (filterDeleted) {
            if (principal == null) {
                throw new AccessDeniedException("Bạn không có quyền xem dữ liệu phòng đã xóa.");
            }
            if (!AccommodationAccessValidator.hasAdminAuthority(principal)) {
                UserAuthProvider authProvider = getUserAuthProvider(principal.getProviderId());
                AccommodationAccessValidator.requireActiveManager(
                        authProvider, roomType.getAccommodation().getAccommodationId());
            }
        } else if (Boolean.TRUE.equals(roomType.getIsDeleted())) {
            throw new NotFoundException("Room type not found with id: " + roomTypeId);
        }

        return roomType.getRooms().stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsDeleted()) == filterDeleted)
                .map(this::mapToRoomSummaryDTO)
                .toList();
    }

    public List<RoomSummaryDTO> getRoomsByRoomType(Long roomTypeId, Boolean isDeleted) {
        RoomType roomType = roomTypeRepository.findById(roomTypeId)
                .orElseThrow(() -> new NotFoundException("Room type not found with id: " + roomTypeId));

        boolean filterDeleted = Boolean.TRUE.equals(isDeleted);
        return roomType.getRooms().stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsDeleted()) == filterDeleted)
                .map(this::mapToRoomSummaryDTO)
                .toList();
    }

    @Transactional
    public List<RoomSummaryDTO> restoreRoomsFromRoomType(String providerId, Long roomTypeId, List<Long> roomIds) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        RoomType roomType = getRoomType(roomTypeId);

        ensureHostHasAccommodation(userAuthProvider, roomType.getAccommodation().getAccommodationId());

        roomType.getRooms().forEach(e -> {
            if (roomIds.contains(e.getRoomId())) {
                e.setIsDeleted(false);
            }
        });

        roomTypeRepository.save(roomType);

        return roomType.getRooms().stream().map(this::mapToRoomSummaryDTO).toList();
    }

    private RoomSummaryDTO mapToRoomSummaryDTO(Room room) {
        return RoomSummaryDTO.builder()
                .roomId(room.getRoomId())
                .roomNumber(room.getName())
                .status(room.getStatus())
                .isDeleted(room.getIsDeleted())
                .build();
    }

    private String resolveMediaUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String resolved = fileUploadService.resolvePublicUrl(raw);
        return resolved != null ? resolved : raw;
    }

    private RoomTypeDetailDTO mapToRoomTypeDetailDTO(RoomType roomType) {
        List<String> resolvedPreviews = roomType.getImagesPreview() == null
                ? null
                : roomType.getImagesPreview().stream().map(this::resolveMediaUrl).toList();
        Accommodation acc = roomType.getAccommodation();
        String fullAddress = acc != null
                ? AddressFormatUtil.formatFullAddress(acc.getAddress(), acc.getCity())
                : null;
        return RoomTypeDetailDTO.builder()
                .roomtypeId(roomType.getRoomtypeId())
                .accommodationId(acc != null ? acc.getAccommodationId() : null)
                .name(roomType.getName())
                .star(roomType.getStar())
                .image(resolveMediaUrl(roomType.getImage()))
                .imagesPreview(resolvedPreviews)
                .price(roomType.getPrice())
                .amenities(roomType.getAmenities())
                .location(fullAddress)
                .localtion(fullAddress)
                .bedroom(roomType.getBedroom())
                .description(roomType.getDescription())
                .capacity(roomType.getCapacity())
                .discount(roomType.getDiscount())
                .status(roomType.getStatus())
                .isDeleted(roomType.getIsDeleted())
                .build();
    }

    public List<RoomTypeSummaryDTO> getRoomTypesByAccommodation(Long accommodationId, Pageable pageable) {
        List<RoomType> roomTypes = roomTypeRepository
                .findByAccommodation_AccommodationIdAndIsDeletedFalse(accommodationId, pageable)
                .toList();

        return roomTypes.stream().map(this::mapToRoomTypeSummaryDTO).toList();
    }

    public List<RoomTypeSummaryDTO> getHostRoomTypes(String providerId, Long accommodationId, Pageable pageable) {
        return getHostRoomTypes(providerId, accommodationId, false, pageable);
    }

    public List<RoomTypeSummaryDTO> getHostRoomTypes(String providerId, Long accommodationId, Boolean isDeleted, Pageable pageable) {
        UserAuthProvider userAuthProvider = getUserAuthProvider(providerId);
        if (userAuthProvider.getUser() != null && userAuthProvider.getUser().getRole() == com.example.hotelbooking.enums.UserRoleEnum.ROLE_ADMIN) {
            boolean filterDeleted = Boolean.TRUE.equals(isDeleted);
            if (accommodationId != null) {
                return roomTypeRepository.findByAccommodation_AccommodationIdAndIsDeleted(accommodationId, filterDeleted, pageable)
                        .stream().map(this::mapToRoomTypeSummaryDTO).toList();
            }
            return roomTypeRepository.findAll(pageable).stream()
                    .filter(rt -> Boolean.TRUE.equals(rt.getIsDeleted()) == filterDeleted)
                    .map(this::mapToRoomTypeSummaryDTO).toList();
        }

        List<AccommodationStaff> staffs = userAuthProvider.getUser() != null
                ? userAuthProvider.getUser().getAccommodationStaffs()
                : null;
        if (staffs == null || staffs.isEmpty()) {
            return List.of();
        }

        boolean filterDeleted = Boolean.TRUE.equals(isDeleted);
        List<Long> managedAccommodationIds;
        if (filterDeleted) {
            managedAccommodationIds = AccommodationAccessValidator.getActiveManagerAccommodationIds(userAuthProvider.getUser());
            if (managedAccommodationIds.isEmpty()) {
                throw new AccessDeniedException("Chỉ Quản lý khách sạn (ROLE_MANAGER) đang hoạt động mới có quyền xem loại phòng đã xóa.");
            }
        } else {
            managedAccommodationIds = AccommodationAccessValidator.getActiveStaffAccommodationIds(userAuthProvider)
                    .stream().toList();
        }

        if (accommodationId != null) {
            if (!managedAccommodationIds.contains(accommodationId)) {
                throw new AccessDeniedException("Accommodation not found with id: " + accommodationId + " for the user.");
            }
            List<RoomType> roomTypes = roomTypeRepository
                    .findByAccommodation_AccommodationIdAndIsDeleted(accommodationId, filterDeleted, pageable)
                    .toList();
            return roomTypes.stream().map(this::mapToRoomTypeSummaryDTO).toList();
        } else {
            if (managedAccommodationIds.isEmpty()) {
                return List.of();
            }
            List<RoomType> roomTypes = roomTypeRepository
                    .findByAccommodation_AccommodationIdInAndIsDeleted(managedAccommodationIds, filterDeleted, pageable)
                    .toList();
            return roomTypes.stream().map(this::mapToRoomTypeSummaryDTO).toList();
        }
    }

    private RoomTypeSummaryDTO mapToRoomTypeSummaryDTO(RoomType roomType) {
        Accommodation acc = roomType.getAccommodation();
        return RoomTypeSummaryDTO.builder()
                .roomtypeId(roomType.getRoomtypeId())
                .name(roomType.getName())
                .star(roomType.getStar())
                .price(roomType.getPrice())
                .image(resolveMediaUrl(roomType.getImage()))
                .discount(roomType.getDiscount())
                .address(acc != null
                        ? AddressFormatUtil.formatFullAddress(acc.getAddress(), acc.getCity())
                        : null)
                .accommodationId(acc != null ? acc.getAccommodationId() : null)
                .accommodationName(acc != null ? acc.getAccommodationName() : null)
                .status(roomType.getStatus())
                .isDeleted(roomType.getIsDeleted())
                .build();
    }

    private UserAuthProvider getUserAuthProvider(String providerId) {
        return userAuthProviderRepository.findByProviderUserId(providerId)
                .orElseThrow(() -> new NotFoundException(
                        "User auth provider not found with providerId: " + providerId));
    }

    private Accommodation getAccommodation(Long accommodationId) {
        return accommodationRepository.findById(accommodationId)
                .orElseThrow(() -> new NotFoundException("Accommodation not found with id: " + accommodationId));
    }

    private RoomType getRoomType(Long roomTypeId) {
        return roomTypeRepository.findById(roomTypeId)
                .orElseThrow(() -> new NotFoundException("Room type not found with id: " + roomTypeId));
    }

    private void ensureHostHasAccommodation(UserAuthProvider userAuthProvider, Long accommodationId) {
        AccommodationAccessValidator.requireActiveManager(userAuthProvider, accommodationId);
    }
}

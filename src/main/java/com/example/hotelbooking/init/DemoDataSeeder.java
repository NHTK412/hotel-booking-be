package com.example.hotelbooking.init;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.AccommodationTypeEnum;
import com.example.hotelbooking.enums.AmenityEnum;
import com.example.hotelbooking.enums.ApprovalStatusEnum;
import com.example.hotelbooking.enums.AuthProviderTypeEnum;
import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Location;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.model.Voucher;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.AccommodationStaffRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.repository.VoucherRepository;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Tự động nạp dữ liệu demo (3 khách sạn, Host + Staff, 6 hạng phòng, 18 phòng vật lý, 2 voucher)
 * CHỈ KHI biến môi trường {@code MOCK_DATA=true} ({@code app.mock-data.enabled=true})
 * và bảng {@code accommodations} đang trống (chống trùng lặp dữ liệu).
 */
@Slf4j
@Component
@Order(200)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.mock-data.enabled", havingValue = "true", matchIfMissing = false)
public class DemoDataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final LocationRepository locationRepository;
    private final AccommodationRepository accommodationRepository;
    private final AccommodationStaffRepository accommodationStaffRepository;
    private final RoomTypeRepository roomTypeRepository;
    private final RoomRepository roomRepository;
    private final VoucherRepository voucherRepository;
    private final BookingRepository bookingRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.mock-data.password:Demo@123456}")
    private String demoPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (accommodationRepository.count() == 0) {
            seedAccommodationsAndCatalog();
        } else {
            log.info("[DemoDataSeeder] Bảng accommodations đã có dữ liệu — bỏ qua nạp khách sạn/phòng.");
        }

        if (bookingRepository.count() == 0) {
            seedDemoBookings();
        } else {
            log.info("[DemoDataSeeder] Bảng bookings đã có dữ liệu — bỏ qua nạp đơn đặt phòng mẫu.");
        }
    }

    private void seedAccommodationsAndCatalog() {
        log.info("[DemoDataSeeder] MOCK_DATA=true và DB đang trống — bắt đầu nạp dữ liệu demo...");

        // 1. Tạo hoặc lấy tài khoản Host / Staff / Customer
        User managerDaNang = getOrCreateUser(
                "manager.danang@hotelbooking.local",
                "Nguyễn Minh Quân (Host Đà Nẵng)",
                "0905111222",
                UserRoleEnum.ROLE_HOST);
        User staffDaNang = getOrCreateUser(
                "staff.danang@hotelbooking.local",
                "Trần Thu Hà (Lễ Tân Đà Nẵng)",
                "0905333444",
                UserRoleEnum.ROLE_HOST);
        User managerSaigon = getOrCreateUser(
                "manager.saigon@hotelbooking.local",
                "Lê Hoàng Nam (Host Đà Lạt & TP.HCM)",
                "0908555666",
                UserRoleEnum.ROLE_HOST);
        getOrCreateUser(
                "customer.demo@hotelbooking.local",
                "Phạm Anh Thư (Khách Hàng Demo)",
                "0912777888",
                UserRoleEnum.ROLE_CUSTOMER);

        // 2. Lấy hoặc tạo 3 địa điểm GPS chuẩn sau sáp nhập (ưu tiên tái sử dụng dữ liệu Flyway V12)
        Location locDaNang = getOrCreateLocation("Thành phố Đà Nẵng", "Phường Sơn Trà",
                "Phường Sơn Trà, Thành phố Đà Nẵng | phuong son tra thanh pho da nang", 16.117165, 108.276061, "w6ugxyh1r16f");
        Location locDaLat = getOrCreateLocation("Tỉnh Lâm Đồng", "Phường Xuân Hương - Đà Lạt",
                "Phường Xuân Hương - Đà Lạt, Tỉnh Lâm Đồng | phuong xuan huong - da lat tinh lam dong", 11.905330, 108.444875, "w6j5exr1sdre");
        Location locHcm = getOrCreateLocation("Thành phố Hồ Chí Minh", "Phường Sài Gòn",
                "Phường Sài Gòn, Thành phố Hồ Chí Minh | phuong sai gon thanh pho ho chi minh", 10.779980, 106.705118, "w3gvk4kmcmyv");

        // 3. Tạo 3 Khách sạn / Khu nghỉ dưỡng
        String imgDaNang = "https://images.unsplash.com/photo-1549294413-26f195200c16?fm=jpg&q=80&w=1200&auto=format&fit=crop";
        String imgDaLat = "https://images.unsplash.com/photo-1729717949780-46e511489c3f?fm=jpg&q=80&w=1200&auto=format&fit=crop";
        String imgHcm = "https://images.unsplash.com/photo-1561501900-3701fa6a0864?fm=jpg&q=80&w=1200&auto=format&fit=crop";

        Accommodation accDaNang = saveAccommodation(
                "Furama Oceanfront Resort Đà Nẵng",
                "Khu nghỉ dưỡng 5 sao ven biển Mỹ Khê với hồ bơi vô cực hướng biển, spa cao cấp và hệ thống biệt thự riêng tư chuẩn quốc tế.",
                "105 Võ Nguyên Giáp", "Phường Sơn Trà", "Thành phố Đà Nẵng",
                16.0398, 108.2512, imgDaNang, AccommodationTypeEnum.RESORT, "w6um9v8", locDaNang);

        Accommodation accDaLat = saveAccommodation(
                "Dalat Pine Hills Boutique Hotel",
                "Khách sạn boutique giữa đồi thông thơ mộng Đà Lạt, ban công săn mây buổi sáng, cách Hồ Xuân Hương chỉ 5 phút di chuyển.",
                "28 Trần Hưng Đạo", "Phường Xuân Hương - Đà Lạt", "Tỉnh Lâm Đồng",
                11.9365, 108.4583, imgDaLat, AccommodationTypeEnum.HOTEL, "w3u6h3r", locDaLat);

        Accommodation accHcm = saveAccommodation(
                "Saigon Skyview Luxury Hotel",
                "Khách sạn hạng sang ngay trung tâm Sài Gòn với tầm nhìn toàn cảnh sông Sài Gòn, phòng gym 24/7 và nhà hàng rooftop.",
                "88 Đồng Khởi", "Phường Sài Gòn", "Thành phố Hồ Chí Minh",
                10.7769, 106.7034, imgHcm, AccommodationTypeEnum.HOTEL, "w3gv51k", locHcm);

        // 4. Gán Host (Manager) & Staff (Receptionist) — Đơn vị 1 (Đà Nẵng) có đủ cả Host & Staff
        saveStaff(accDaNang, managerDaNang, AccommodationStaffRoleEnum.ROLE_MANAGER);
        saveStaff(accDaNang, staffDaNang, AccommodationStaffRoleEnum.ROLE_RECEPTIONIST);
        saveStaff(accDaLat, managerSaigon, AccommodationStaffRoleEnum.ROLE_MANAGER);
        saveStaff(accHcm, managerSaigon, AccommodationStaffRoleEnum.ROLE_MANAGER);

        // 5. Tạo 6 Hạng phòng + 18 Phòng vật lý
        seedRoomTypeWithRooms(accDaNang, "Deluxe Ocean View King", 5, 2450000.0, 10.0, 2, 1,
                "Phòng Deluxe 45m2 với ban công hướng biển Mỹ Khê, giường King size êm ái, bồn tắm nằm và buffet sáng miễn phí cho 2 khách.",
                "https://images.unsplash.com/photo-1770232274485-b35ee5092cbe?fm=jpg&q=80&w=1200&auto=format&fit=crop",
                imgDaNang,
                List.of(AmenityEnum.WIFI, AmenityEnum.AIR_CONDITIONING, AmenityEnum.SWIMMING_POOL,
                        AmenityEnum.BREAKFAST_INCLUDED, AmenityEnum.TV, AmenityEnum.MINI_BAR),
                List.of("DN-101", "DN-102", "DN-103"));

        seedRoomTypeWithRooms(accDaNang, "Oceanfront Pool Villa 2BR", 5, 5800000.0, 15.0, 4, 2,
                "Biệt thự 2 phòng ngủ 140m2 có hồ bơi riêng, phòng khách rộng thoáng, lối đi thẳng ra bãi biển và dịch vụ quản gia riêng.",
                "https://images.unsplash.com/photo-1611892440504-42a792e24d32?fm=jpg&q=80&w=1200&auto=format&fit=crop",
                imgDaNang,
                List.of(AmenityEnum.WIFI, AmenityEnum.AIR_CONDITIONING, AmenityEnum.SWIMMING_POOL,
                        AmenityEnum.SPA, AmenityEnum.ROOM_SERVICE, AmenityEnum.BREAKFAST_INCLUDED, AmenityEnum.PARKING),
                List.of("VL-201", "VL-202", "VL-203"));

        seedRoomTypeWithRooms(accDaLat, "Pine View Deluxe Twin", 4, 1250000.0, 10.0, 2, 1,
                "Phòng 36m2 nội thất gỗ ấm cúng nhìn ra rừng thông xanh mướt, có lò sưởi điện, trà atiso chào mừng và bữa sáng kiểu Âu.",
                "https://images.unsplash.com/photo-1765547090903-348b711f0eee?fm=jpg&q=80&w=1200&auto=format&fit=crop",
                imgDaLat,
                List.of(AmenityEnum.WIFI, AmenityEnum.BREAKFAST_INCLUDED, AmenityEnum.TV,
                        AmenityEnum.PARKING, AmenityEnum.ROOM_SERVICE),
                List.of("DL-101", "DL-102", "DL-103"));

        seedRoomTypeWithRooms(accDaLat, "Romantic Attic Suite", 5, 2100000.0, 5.0, 2, 1,
                "Phòng Suite áp mái 58m2 thiết kế phong cách Pháp lãng mạn, bồn tắm view đồi thông và minibar miễn phí ngày đầu.",
                "https://images.unsplash.com/photo-1759328257280-28bdb3050be3?fm=jpg&q=80&w=1200&auto=format&fit=crop",
                imgDaLat,
                List.of(AmenityEnum.WIFI, AmenityEnum.BREAKFAST_INCLUDED, AmenityEnum.MINI_BAR,
                        AmenityEnum.SPA, AmenityEnum.TV, AmenityEnum.PARKING),
                List.of("DL-201", "DL-202", "DL-203"));

        seedRoomTypeWithRooms(accHcm, "Executive City View Room", 5, 1850000.0, 0.0, 2, 1,
                "Phòng hạng thương gia 40m2 tầng cao ngắm trọn trung tâm Quận 1, bàn làm việc chuẩn ergonomic, Wi-Fi tốc độ cao và quyền vào phòng gym.",
                "https://images.unsplash.com/photo-1618773928121-c32242e63f39?fm=jpg&q=80&w=1200&auto=format&fit=crop",
                imgHcm,
                List.of(AmenityEnum.WIFI, AmenityEnum.AIR_CONDITIONING, AmenityEnum.GYM,
                        AmenityEnum.TV, AmenityEnum.MINI_BAR, AmenityEnum.ROOM_SERVICE),
                List.of("SG-301", "SG-302", "SG-303"));

        seedRoomTypeWithRooms(accHcm, "Presidential Family Suite", 5, 4200000.0, 12.0, 4, 2,
                "Căn hộ Suite 110m2 gồm 2 phòng ngủ tách biệt, phòng khách sang trọng, tầm nhìn toàn cảnh sông Sài Gòn và đặc quyền Executive Lounge.",
                "https://images.unsplash.com/photo-1590490360182-c33d57733427?fm=jpg&q=80&w=1200&auto=format&fit=crop",
                imgHcm,
                List.of(AmenityEnum.WIFI, AmenityEnum.AIR_CONDITIONING, AmenityEnum.SWIMMING_POOL,
                        AmenityEnum.GYM, AmenityEnum.SPA, AmenityEnum.BREAKFAST_INCLUDED,
                        AmenityEnum.PARKING, AmenityEnum.ROOM_SERVICE),
                List.of("SG-501", "SG-502", "SG-503"));

        // 6. Tạo 2 Voucher demo (chỉ tạo nếu chưa có voucher)
        if (voucherRepository.count() == 0) {
            LocalDateTime now = LocalDateTime.now();
            voucherRepository.save(Voucher.builder()
                    .code("WELCOME10")
                    .scope(VoucherScopeEnum.PLATFORM)
                    .discountType(VoucherDiscountTypeEnum.PERCENTAGE)
                    .discountValue(new BigDecimal("10.00"))
                    .maxDiscountAmount(new BigDecimal("500000.00"))
                    .minOrderValue(new BigDecimal("1000000.00"))
                    .totalQuota(100)
                    .usedCount(0)
                    .maxUsagePerUser(2)
                    .startAt(now)
                    .endAt(now.plusDays(90))
                    .status(StatusEnum.ACTIVE)
                    .isDeleted(false)
                    .build());

            voucherRepository.save(Voucher.builder()
                    .code("DANANG200K")
                    .scope(VoucherScopeEnum.ACCOMMODATION)
                    .accommodation(accDaNang)
                    .discountType(VoucherDiscountTypeEnum.FIXED_AMOUNT)
                    .discountValue(new BigDecimal("200000.00"))
                    .maxDiscountAmount(new BigDecimal("200000.00"))
                    .minOrderValue(new BigDecimal("1500000.00"))
                    .totalQuota(50)
                    .usedCount(0)
                    .maxUsagePerUser(2)
                    .startAt(now)
                    .endAt(now.plusDays(90))
                    .status(StatusEnum.ACTIVE)
                    .isDeleted(false)
                    .build());
        }

        log.info("[DemoDataSeeder] Hoàn tất nạp mock data: 3 khách sạn, 4 tài khoản, 6 hạng phòng, 18 phòng, 2 voucher.");
    }

    private void seedDemoBookings() {
        List<Room> rooms = roomRepository.findAll();
        if (rooms.isEmpty()) {
            return;
        }
        User customer = getOrCreateUser(
                "customer.demo@hotelbooking.local",
                "Phạm Anh Thư (Khách Hàng Demo)",
                "0912777888",
                UserRoleEnum.ROLE_CUSTOMER);

        int year = LocalDateTime.now().getYear();
        Object[][] specs = {
                { 1, 10, 2, 4410000.0, BookingStatusEnum.CHECKED_OUT, "Nguyễn Văn An", "0901111222" },
                { 2, 14, 3, 7350000.0, BookingStatusEnum.CHECKED_OUT, "Trần Thị Bình", "0902222333" },
                { 3, 20, 2, 9860000.0, BookingStatusEnum.CHECKED_OUT, "Lê Quốc Cường", "0903333444" },
                { 4, 8,  2, 2250000.0, BookingStatusEnum.CANCELED,    "Phạm Minh Đức", "0904444555" },
                { 5, 18, 2, 3990000.0, BookingStatusEnum.CHECKED_OUT, "Hoàng Mai Linh", "0905555666" },
                { 6, 12, 3, 5550000.0, BookingStatusEnum.CHECKED_OUT, "Vũ Gia Huy", "0906666777" },
                { 7, 22, 2, 7392000.0, BookingStatusEnum.CHECKED_OUT, "Đặng Khánh Vy", "0907777888" },
                { 9, 15, 2, 4930000.0, BookingStatusEnum.CONFIRMED,   "Bùi Thanh Tùng", "0908888999" },
                { 11, 5, 2, 3700000.0, BookingStatusEnum.CHECKED_IN,  "Phạm Anh Thư", "0912777888" },
                { 12, 6, 2, 2205000.0, BookingStatusEnum.WAITING_FOR_PAYMENT, "Ngô Hải Đăng", "0919999000" }
        };

        for (int i = 0; i < specs.length; i++) {
            Object[] s = specs[i];
            int month = (int) s[0];
            int day = (int) s[1];
            int nights = (int) s[2];
            double finalPrice = (double) s[3];
            BookingStatusEnum status = (BookingStatusEnum) s[4];

            Room room = rooms.get(i % rooms.size());
            LocalDateTime checkIn = LocalDateTime.of(year, month, day, 14, 0);
            LocalDateTime checkOut = checkIn.plusDays(nights).withHour(12).withMinute(0);

            Booking booking = new Booking();
            booking.setUser(customer);
            booking.setRoom(room);
            booking.setCheckInAt(checkIn);
            booking.setCheckOutAt(checkOut);
            booking.setOriginalPrice(finalPrice);
            booking.setDiscountedPrice(finalPrice);
            booking.setFinalPrice(finalPrice);
            booking.setStatus(status);
            booking.setCustomerName((String) s[5]);
            booking.setCustomerPhone((String) s[6]);
            booking.setCustomerEmail(customer.getEmail());
            if (status == BookingStatusEnum.WAITING_FOR_PAYMENT) {
                booking.setExpiredAt(LocalDateTime.now().plusMinutes(15));
            }
            bookingRepository.save(booking);
        }
        log.info("[DemoDataSeeder] Hoàn tất nạp {} đơn đặt phòng mẫu cho năm {}.", specs.length, year);
    }

    private User getOrCreateUser(String email, String name, String phone, UserRoleEnum role) {
        return userRepository.findByEmail(email).orElseGet(() -> {
            User user = new User();
            user.setEmail(email);
            user.setName(name);
            user.setPhone(phone);
            user.setRole(role);
            user.setStatus(StatusEnum.ACTIVE);
            user.setIsActive(true);
            user.setIsDeleted(false);

            UserAuthProvider provider = new UserAuthProvider();
            provider.setType(AuthProviderTypeEnum.LOCAL);
            provider.setProviderUserId(email);
            provider.setPassword(passwordEncoder.encode(demoPassword));
            provider.setUser(user);
            user.getAuthProviders().add(provider);

            return userRepository.save(user);
        });
    }

    private Location getOrCreateLocation(String province, String district, String searchVector,
            double lat, double lng, String geoHash) {
        return locationRepository.findFirstByProvinceNameIgnoreCaseAndDistrictNameIgnoreCase(province, district)
                .orElseGet(() -> {
                    Location loc = new Location();
                    loc.setProvinceName(province);
                    loc.setDistrictName(district);
                    loc.setSearchVector(searchVector);
                    loc.setLatitude(lat);
                    loc.setLongitude(lng);
                    loc.setGeoHash(geoHash);
                    return locationRepository.save(loc);
                });
    }

    private Accommodation saveAccommodation(String name, String desc, String address, String district, String city,
            double lat, double lng, String image, AccommodationTypeEnum type, String geohash, Location location) {
        Accommodation acc = new Accommodation();
        acc.setAccommodationName(name);
        acc.setDescription(desc);
        acc.setAddress(address);
        acc.setDistrict(district);
        acc.setCity(city);
        acc.setLatitude(lat);
        acc.setLongitude(lng);
        acc.setImage(image);
        acc.setType(type);
        acc.setGeohash(geohash);
        acc.setLocation(location);
        acc.setApprovalStatus(ApprovalStatusEnum.APPROVED);
        acc.setIsDeleted(false);
        return accommodationRepository.save(acc);
    }

    private void saveStaff(Accommodation acc, User user, AccommodationStaffRoleEnum role) {
        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(acc);
        staff.setUser(user);
        staff.setRole(role);
        staff.setStatus(StatusEnum.ACTIVE);
        staff.setIsDeleted(false);
        accommodationStaffRepository.save(staff);
    }

    private void seedRoomTypeWithRooms(Accommodation acc, String name, int star, double price, double discount,
            int capacity, int bedroom, String desc, String mainImage, String secondaryImage,
            List<AmenityEnum> amenities, List<String> roomNames) {
        RoomType rt = new RoomType();
        rt.setAccommodation(acc);
        rt.setName(name);
        rt.setStatus(StatusEnum.ACTIVE);
        rt.setIsDeleted(false);
        rt.setStar(star);
        rt.setPrice(price);
        rt.setDiscount(discount);
        rt.setCapacity(capacity);
        rt.setBedroom(bedroom);
        rt.setDescription(desc);
        rt.setImage(mainImage);
        rt.setImagesPreview(List.of(mainImage, secondaryImage));
        rt.setAmenities(amenities);
        RoomType savedRt = roomTypeRepository.save(rt);

        for (String roomName : roomNames) {
            Room room = new Room();
            room.setRoomType(savedRt);
            room.setName(roomName);
            room.setStatus(StatusEnum.ACTIVE);
            room.setIsDeleted(false);
            roomRepository.save(room);
        }
    }
}

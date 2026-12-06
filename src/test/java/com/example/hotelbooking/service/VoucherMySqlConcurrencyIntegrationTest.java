package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.hotelbooking.dto.booking.BookingDetailDTO;
import com.example.hotelbooking.dto.booking.BookingRequestDTO;
import com.example.hotelbooking.enums.AccommodationTypeEnum;
import com.example.hotelbooking.enums.AuthProviderTypeEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.VoucherDiscountTypeEnum;
import com.example.hotelbooking.enums.VoucherScopeEnum;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Location;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.model.Voucher;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.repository.VoucherRepository;
import com.example.hotelbooking.util.BookingPolicyConstants;

@SpringBootTest
@DisplayName("Real MySQL Concurrency Integration Tests for Atomic Voucher Quota (HBV2-20)")
class VoucherMySqlConcurrencyIntegrationTest {

    @Autowired
    private BookingService bookingService;
    @Autowired
    private VoucherRepository voucherRepository;
    @Autowired
    private LocationRepository locationRepository;
    @Autowired
    private AccommodationRepository accommodationRepository;
    @Autowired
    private RoomTypeRepository roomTypeRepository;
    @Autowired
    private RoomRepository roomRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserAuthProviderRepository userAuthProviderRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("15 luồng đồng thời áp voucher totalQuota=3 -> đúng 3 thành công, 12 trả 409 VOUCHER_EXHAUSTED, và hủy đơn hoàn lại quota")
    void concurrent15ThreadsCompeteForQuota3AndReleaseOnCancel() throws InterruptedException {
        String tag = String.valueOf(System.nanoTime());

        Location loc = new Location();
        loc.setProvinceName("VoucherCity");
        loc.setDistrictName("VoucherDist-" + tag);
        loc.setLatitude(10.0);
        loc.setLongitude(106.0);
        loc = locationRepository.save(loc);

        Accommodation acc = new Accommodation();
        acc.setAccommodationName("Voucher Hotel " + tag);
        acc.setAddress("123 Promo St");
        acc.setDistrict("VoucherDist");
        acc.setCity("VoucherCity");
        acc.setType(AccommodationTypeEnum.HOTEL);
        acc.setLocation(loc);
        acc.setIsDeleted(false);
        acc = accommodationRepository.save(acc);

        RoomType rt = new RoomType();
        rt.setName("Promo Room " + tag);
        rt.setPrice(1000000.0);
        rt.setDiscount(0.0);
        rt.setCapacity(2);
        rt.setBedroom(1);
        rt.setStatus(StatusEnum.ACTIVE);
        rt.setIsDeleted(false);
        rt.setAccommodation(acc);
        rt = roomTypeRepository.save(rt);

        List<Long> roomIds = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            Room r = new Room();
            r.setName("VR-" + tag + "-" + i);
            r.setStatus(StatusEnum.ACTIVE);
            r.setIsDeleted(false);
            r.setRoomType(rt);
            roomIds.add(roomRepository.save(r).getRoomId());
        }

        List<Long> userIds = new ArrayList<>();
        List<String> providerIds = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            String email = "vuser-" + tag + "-" + i + "@test.local";
            User u = new User();
            u.setName("Voucher User " + i);
            u.setEmail(email);
            u.setRole(UserRoleEnum.ROLE_CUSTOMER);
            u.setStatus(StatusEnum.ACTIVE);
            u.setIsActive(true);
            u.setIsDeleted(false);
            u = userRepository.save(u);
            userIds.add(u.getId());

            UserAuthProvider uap = new UserAuthProvider();
            uap.setType(AuthProviderTypeEnum.LOCAL);
            uap.setProviderUserId(email);
            uap.setPassword("$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha");
            uap.setUser(u);
            userAuthProviderRepository.save(uap);
            providerIds.add(email);
        }

        String voucherCode = "FLASH" + tag.substring(Math.max(0, tag.length() - 8));
        LocalDateTime now = LocalDateTime.now(BookingPolicyConstants.SYSTEM_ZONE_ID);
        Voucher voucher = Voucher.builder()
                .code(voucherCode)
                .scope(VoucherScopeEnum.PLATFORM)
                .discountType(VoucherDiscountTypeEnum.FIXED_AMOUNT)
                .discountValue(new BigDecimal("100000.00"))
                .minOrderValue(new BigDecimal("500000.00"))
                .totalQuota(3)
                .usedCount(0)
                .maxUsagePerUser(1)
                .startAt(now.minusHours(1))
                .endAt(now.plusDays(7))
                .status(StatusEnum.ACTIVE)
                .isDeleted(false)
                .build();
        voucher = voucherRepository.save(voucher);

        final Long roomTypeId = rt.getRoomtypeId();
        final Long voucherId = voucher.getVoucherId();
        final LocalDate checkIn = LocalDate.now(BookingPolicyConstants.SYSTEM_ZONE_ID).plusDays(5);
        final LocalDate checkOut = checkIn.plusDays(1);

        int threads = 15;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger exhaustedCount = new AtomicInteger(0);
        List<BookingDetailDTO> succeededBookings = Collections.synchronizedList(new ArrayList<>());
        List<String> succeededProviders = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        try {
            for (int i = 0; i < threads; i++) {
                final String providerId = providerIds.get(i);
                final int idx = i;
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        BookingRequestDTO req = BookingRequestDTO.builder()
                                .customerName("Guest " + idx)
                                .customerPhone("0901234567")
                                .customerEmail(providerId)
                                .checkInDate(checkIn)
                                .checkOutDate(checkOut)
                                .roomTypeId(roomTypeId)
                                .voucherCode(voucherCode)
                                .build();
                        BookingDetailDTO res = bookingService.createBooking(providerId, req);
                        successCount.incrementAndGet();
                        succeededBookings.add(res);
                        succeededProviders.add(providerId);
                    } catch (ConflictException ce) {
                        if ("VOUCHER_EXHAUSTED".equals(ce.getErrorCode())) {
                            exhaustedCount.incrementAndGet();
                        } else {
                            unexpectedErrors.add(ce);
                        }
                    } catch (Throwable t) {
                        unexpectedErrors.add(t);
                    } finally {
                        done.countDown();
                    }
                });
            }

            ready.await();
            start.countDown();
            done.await();

            assertEquals(List.of(), unexpectedErrors, "Không được phát sinh lỗi ngoài ý muốn");
            assertEquals(3, successCount.get(), "Phải có đúng 3 luồng đặt phòng áp voucher thành công");
            assertEquals(12, exhaustedCount.get(), "Phải có đúng 12 luồng trả về 409 VOUCHER_EXHAUSTED");

            Voucher afterRedeem = voucherRepository.findById(voucherId).orElseThrow();
            assertEquals(3, afterRedeem.getUsedCount(), "used_count trong DB phải đúng bằng 3");

            // Kiểm tra giá sau khi áp voucher (1,000,000 - 100,000 = 900,000)
            for (BookingDetailDTO b : succeededBookings) {
                assertEquals(900000.0, b.getFinalPrice());
                assertEquals(voucherCode, b.getVoucherCode());
                assertEquals(new BigDecimal("100000.00"), b.getVoucherDiscountAmount());
            }

            // Hủy 1 đơn -> quota phải hoàn lại từ 3 xuống 2
            BookingDetailDTO firstBooking = succeededBookings.get(0);
            String firstProvider = succeededProviders.get(0);
            bookingService.cancelBookingByCustomer(firstProvider, firstBooking.getBookingId());

            Voucher afterCancel = voucherRepository.findById(voucherId).orElseThrow();
            assertEquals(2, afterCancel.getUsedCount(), "Sau khi hủy 1 đơn, used_count phải giảm về 2");
        } finally {
            pool.shutdownNow();
            jdbcTemplate.update("DELETE FROM voucher_usages WHERE voucher_id = ?", voucherId);
            jdbcTemplate.update("DELETE FROM vouchers WHERE voucher_id = ?", voucherId);
            if (!roomIds.isEmpty()) {
                String placeholders = String.join(",", Collections.nCopies(roomIds.size(), "?"));
                jdbcTemplate.update("DELETE FROM bookings WHERE room_id IN (" + placeholders + ")", roomIds.toArray());
                jdbcTemplate.update("DELETE FROM rooms WHERE room_id IN (" + placeholders + ")", roomIds.toArray());
            }
            jdbcTemplate.update("DELETE FROM room_types WHERE roomtype_id = ?", roomTypeId);
            jdbcTemplate.update("DELETE FROM accommodations WHERE accommodation_id = ?", acc.getAccommodationId());
            jdbcTemplate.update("DELETE FROM locations WHERE location_id = ?", loc.getLocationId());
            for (Long uid : userIds) {
                jdbcTemplate.update("DELETE FROM notifications WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM user_auth_provider WHERE user_id = ?", uid);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", uid);
            }
        }
    }
}

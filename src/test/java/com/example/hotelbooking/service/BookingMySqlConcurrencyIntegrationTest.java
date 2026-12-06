package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.exception.NotFoundException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Location;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;

@SpringBootTest
@DisplayName("Real MySQL Multi-Threaded Concurrency Tests for FOR UPDATE SKIP LOCKED (HBV2-14)")
class BookingMySqlConcurrencyIntegrationTest {

    @Autowired
    private BookingService bookingService;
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

    private record SeedFixture(Long accId, Long roomTypeId, List<Long> roomIds, Long userId, String providerId) {
    }

    private SeedFixture seedFixture(int roomCount, boolean accommodationDeleted) {
        String tag = String.valueOf(System.nanoTime());

        Location loc = new Location();
        loc.setProvinceName("TestCity");
        loc.setDistrictName("TestDist-" + tag);
        loc.setLatitude(10.0);
        loc.setLongitude(106.0);
        loc = locationRepository.save(loc);

        Accommodation acc = new Accommodation();
        acc.setAccommodationName("Concurrency Hotel " + tag);
        acc.setAddress("123 Test St");
        acc.setDistrict("TestDist");
        acc.setCity("TestCity");
        acc.setType(AccommodationTypeEnum.HOTEL);
        acc.setLocation(loc);
        acc.setIsDeleted(accommodationDeleted);
        acc = accommodationRepository.save(acc);

        RoomType rt = new RoomType();
        rt.setName("Deluxe " + tag);
        rt.setPrice(1000000.0);
        rt.setDiscount(0.0);
        rt.setCapacity(2);
        rt.setBedroom(1);
        rt.setStatus(StatusEnum.ACTIVE);
        rt.setIsDeleted(false);
        rt.setAccommodation(acc);
        rt = roomTypeRepository.save(rt);

        List<Long> roomIds = new ArrayList<>();
        for (int i = 1; i <= roomCount; i++) {
            Room r = new Room();
            r.setName("R-" + tag + "-" + i);
            r.setStatus(StatusEnum.ACTIVE);
            r.setIsDeleted(false);
            r.setRoomType(rt);
            roomIds.add(roomRepository.save(r).getRoomId());
        }

        String email = "conc-" + tag + "@test.local";
        User user = new User();
        user.setName("Concurrency User");
        user.setEmail(email);
        user.setRole(UserRoleEnum.ROLE_CUSTOMER);
        user.setStatus(StatusEnum.ACTIVE);
        user.setIsActive(true);
        user.setIsDeleted(false);
        user = userRepository.save(user);

        UserAuthProvider uap = new UserAuthProvider();
        uap.setType(AuthProviderTypeEnum.LOCAL);
        uap.setProviderUserId(email);
        uap.setUser(user);
        userAuthProviderRepository.save(uap);

        return new SeedFixture(acc.getAccommodationId(), rt.getRoomtypeId(), roomIds, user.getId(), email);
    }

    private void cleanupFixture(SeedFixture f) {
        for (Long rid : f.roomIds()) {
            jdbcTemplate.update("DELETE FROM bookings WHERE room_id = ?", rid);
            jdbcTemplate.update("DELETE FROM rooms WHERE room_id = ?", rid);
        }
        jdbcTemplate.update("DELETE FROM room_types WHERE roomtype_id = ?", f.roomTypeId());
        jdbcTemplate.update("DELETE FROM accommodations WHERE accommodation_id = ?", f.accId());
        jdbcTemplate.update("DELETE FROM notifications WHERE user_id = ?", f.userId());
        jdbcTemplate.update("DELETE FROM user_auth_provider WHERE user_id = ?", f.userId());
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", f.userId());
    }

    @Test
    @DisplayName("MySQL Real Concurrency: 30 threads tranh 1 phòng cuối -> đúng 1 thành công, 29 409 Conflict, 0 Overbooking")
    void realMySql_30ThreadsCompeteFor1LastRoom_only1Succeeds() throws InterruptedException {
        SeedFixture f = seedFixture(1, false);
        try {
            int threads = 30;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(threads);

            AtomicInteger success = new AtomicInteger(0);
            AtomicInteger conflict = new AtomicInteger(0);
            AtomicInteger unexpected = new AtomicInteger(0);

            BookingRequestDTO req = BookingRequestDTO.builder()
                    .roomTypeId(f.roomTypeId())
                    .customerName("Test Guest")
                    .customerPhone("0901234567")
                    .customerEmail(f.providerId())
                    .checkInDate(LocalDate.now().plusDays(10))
                    .checkOutDate(LocalDate.now().plusDays(12))
                    .build();

            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        BookingDetailDTO res = bookingService.createBooking(f.providerId(), req);
                        if (res != null) {
                            success.incrementAndGet();
                        }
                    } catch (ConflictException e) {
                        if ("ROOM_NOT_AVAILABLE".equals(e.getErrorCode())) {
                            conflict.incrementAndGet();
                        } else {
                            unexpected.incrementAndGet();
                        }
                    } catch (Exception e) {
                        unexpected.incrementAndGet();
                    } finally {
                        done.countDown();
                    }
                });
            }

            ready.await();
            start.countDown();
            done.await();
            pool.shutdown();

            assertEquals(1, success.get());
            assertEquals(29, conflict.get());
            assertEquals(0, unexpected.get());
        } finally {
            cleanupFixture(f);
        }
    }

    @Test
    @DisplayName("MySQL Real Concurrency: 10 threads đặt 5 phòng trống -> đúng 5 thành công vào 5 room_id khác nhau, 0 False 409")
    void realMySql_10ThreadsBook5Rooms_5DistinctRoomsBooked() throws InterruptedException {
        SeedFixture f = seedFixture(5, false);
        try {
            int threads = 10;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(threads);

            AtomicInteger success = new AtomicInteger(0);
            AtomicInteger conflict = new AtomicInteger(0);
            Set<String> assignedRoomNumbers = Collections.synchronizedSet(new HashSet<>());

            BookingRequestDTO req = BookingRequestDTO.builder()
                    .roomTypeId(f.roomTypeId())
                    .customerName("Test Guest")
                    .customerPhone("0901234567")
                    .customerEmail(f.providerId())
                    .checkInDate(LocalDate.now().plusDays(15))
                    .checkOutDate(LocalDate.now().plusDays(17))
                    .build();

            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        BookingDetailDTO res = bookingService.createBooking(f.providerId(), req);
                        if (res != null) {
                            success.incrementAndGet();
                            assignedRoomNumbers.add(res.getRoomNumber());
                        }
                    } catch (ConflictException e) {
                        if ("ROOM_NOT_AVAILABLE".equals(e.getErrorCode())) {
                            conflict.incrementAndGet();
                        }
                    } catch (Exception ignored) {
                    } finally {
                        done.countDown();
                    }
                });
            }

            ready.await();
            start.countDown();
            done.await();
            pool.shutdown();

            assertEquals(5, success.get());
            assertEquals(5, assignedRoomNumbers.size(), "Cả 5 đơn phải vào 5 phòng vật lý khác nhau (SKIP LOCKED)");
            assertEquals(5, conflict.get());
        } finally {
            cleanupFixture(f);
        }
    }

    @Test
    @DisplayName("Không thể đặt phòng của khách sạn đã bị xóa mềm (a.is_deleted = true)")
    void cannotBookRoomOfDeletedAccommodation() {
        SeedFixture f = seedFixture(1, true);
        try {
            BookingRequestDTO req = BookingRequestDTO.builder()
                    .roomTypeId(f.roomTypeId())
                    .customerName("Test Guest")
                    .customerPhone("0901234567")
                    .customerEmail(f.providerId())
                    .checkInDate(LocalDate.now().plusDays(5))
                    .checkOutDate(LocalDate.now().plusDays(7))
                    .build();

            assertThrows(NotFoundException.class, () -> bookingService.createBooking(f.providerId(), req));
        } finally {
            cleanupFixture(f);
        }
    }
}

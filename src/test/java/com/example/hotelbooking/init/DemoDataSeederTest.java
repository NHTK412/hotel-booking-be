package com.example.hotelbooking.init;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Location;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.AccommodationStaffRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.RoomRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.repository.VoucherRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for DemoDataSeeder (MOCK_DATA=true & Idempotency Guard)")
class DemoDataSeederTest {

    @Mock private UserRepository userRepository;
    @Mock private LocationRepository locationRepository;
    @Mock private AccommodationRepository accommodationRepository;
    @Mock private AccommodationStaffRepository accommodationStaffRepository;
    @Mock private RoomTypeRepository roomTypeRepository;
    @Mock private RoomRepository roomRepository;
    @Mock private VoucherRepository voucherRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private DemoDataSeeder seeder;

    @BeforeEach
    void setUp() {
        seeder = new DemoDataSeeder(
                userRepository,
                locationRepository,
                accommodationRepository,
                accommodationStaffRepository,
                roomTypeRepository,
                roomRepository,
                voucherRepository,
                bookingRepository,
                passwordEncoder);
        ReflectionTestUtils.setField(seeder, "demoPassword", "Demo@123456");
    }

    @Test
    @DisplayName("Bỏ qua hoàn toàn nếu bảng accommodations và bookings đều đã có dữ liệu (chống trùng lặp)")
    void skipsSeedingWhenAccommodationsAndBookingsAlreadyExist() {
        when(accommodationRepository.count()).thenReturn(3L);
        when(bookingRepository.count()).thenReturn(10L);

        seeder.run(null);

        verify(userRepository, never()).save(any());
        verify(locationRepository, never()).save(any());
        verify(accommodationRepository, never()).save(any());
        verify(roomTypeRepository, never()).save(any());
        verify(roomRepository, never()).save(any());
        verify(voucherRepository, never()).save(any());
        verify(bookingRepository, never()).save(any());
    }

    @Test
    @DisplayName("Nạp đủ 4 user, 3 location, 3 khách sạn, 4 staff, 6 hạng phòng, 18 phòng, 2 voucher và 10 booking khi DB trống")
    void seedsAllDemoEntitiesWhenDatabaseIsEmpty() {
        when(accommodationRepository.count()).thenReturn(0L);
        when(voucherRepository.count()).thenReturn(0L);
        when(bookingRepository.count()).thenReturn(0L);
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encoded");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(locationRepository.save(any(Location.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accommodationRepository.save(any(Accommodation.class))).thenAnswer(inv -> inv.getArgument(0));
        when(roomTypeRepository.save(any(RoomType.class))).thenAnswer(inv -> inv.getArgument(0));
        Room sampleRoom = new Room();
        sampleRoom.setName("DN-101");
        when(roomRepository.findAll()).thenReturn(List.of(sampleRoom));

        seeder.run(null);

        verify(userRepository, times(5)).save(any(User.class));
        verify(locationRepository, times(3)).save(any(Location.class));
        verify(accommodationRepository, times(3)).save(any(Accommodation.class));
        verify(accommodationStaffRepository, times(4)).save(any());
        verify(roomTypeRepository, times(6)).save(any(RoomType.class));
        verify(roomRepository, times(18)).save(any());
        verify(voucherRepository, times(2)).save(any());
        verify(bookingRepository, times(10)).save(any(Booking.class));
    }
}

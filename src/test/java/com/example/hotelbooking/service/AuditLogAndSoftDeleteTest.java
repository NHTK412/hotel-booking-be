package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.hotelbooking.enums.AccommodationStaffRoleEnum;
import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.event.AuditLogRecordedEvent;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.AccommodationStaff;
import com.example.hotelbooking.model.AuditLog;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.AuditLogRepository;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.LocationRepository;
import com.example.hotelbooking.repository.RoomTypeRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests for Immutable AuditLog & Soft-Delete Protection (HBV2-22)")
class AuditLogAndSoftDeleteTest {

    @Mock
    private AuditLogRepository auditLogRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private AccommodationRepository accommodationRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private LocationRepository locationRepository;
    @Mock
    private UserAuthProviderRepository userAuthProviderRepository;
    @Mock
    private FileUploadService fileUploadService;
    @Mock
    private RoomTypeRepository roomTypeRepository;
    @Mock
    private BookingRepository bookingRepository;

    @Test
    @DisplayName("AuditLog lưu đủ beforeState, afterState, traceId và phát AuditLogRecordedEvent")
    void recordAuditLogCapturesStatesAndTraceId() {
        AuditLogService service = new AuditLogService(auditLogRepository, eventPublisher);
        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> {
            AuditLog a = inv.getArgument(0);
            ReflectionTestUtils.setField(a, "auditId", 500L);
            return a;
        });

        MDC.put("traceId", "trace-xyz-999");
        try {
            AuditLog saved = service.record(
                    1L, "ROLE_ADMIN", "APPROVE_REFUND", "REFUND", "90",
                    Map.of("status", "PENDING"),
                    Map.of("status", "COMPLETED"));

            ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
            verify(auditLogRepository).save(captor.capture());
            assertEquals("trace-xyz-999", captor.getValue().getTraceId());
            assertTrue(captor.getValue().getBeforeState().contains("PENDING"));
            assertTrue(captor.getValue().getAfterState().contains("COMPLETED"));
            assertEquals(500L, saved.getAuditId());
            verify(eventPublisher).publishEvent(any(AuditLogRecordedEvent.class));
        } finally {
            MDC.clear();
        }
    }

    @Test
    @DisplayName("AuditLog entity chặn UPDATE và DELETE (append-only immutable)")
    void auditLogIsImmutable() throws Exception {
        AuditLog logEntry = AuditLog.builder().auditId(1L).action("TEST").entityType("USER").build();
        var preUpdate = AuditLog.class.getDeclaredMethod("onUpdateForbidden");
        var preRemove = AuditLog.class.getDeclaredMethod("onDeleteForbidden");
        preUpdate.setAccessible(true);
        preRemove.setAccessible(true);

        assertThrows(java.lang.reflect.InvocationTargetException.class, () -> preUpdate.invoke(logEntry));
        assertThrows(java.lang.reflect.InvocationTargetException.class, () -> preRemove.invoke(logEntry));
    }

    @Test
    @DisplayName("Chặn xóa mềm Accommodation / RoomType / Room đang có booking active (409 DELETE_CONFLICT_LINKED_DATA)")
    void blockSoftDeleteWhenActiveBookingsExist() {
        Accommodation acc = new Accommodation();
        acc.setAccommodationId(10L);
        acc.setIsDeleted(false);

        AccommodationService accService = new AccommodationService(
                accommodationRepository, userRepository, locationRepository, userAuthProviderRepository, fileUploadService);
        ReflectionTestUtils.setField(accService, "bookingRepository", bookingRepository);

        when(accommodationRepository.findById(10L)).thenReturn(Optional.of(acc));
        when(bookingRepository.existsActiveBookingByAccommodationId(10L)).thenReturn(true);

        ConflictException accEx = assertThrows(ConflictException.class, () -> accService.deleteAccommodation(10L));
        assertEquals("DELETE_CONFLICT_LINKED_DATA", accEx.getErrorCode());

        // RoomType & Room soft-delete conflict
        User mgr = new User();
        mgr.setId(2L);
        mgr.setRole(UserRoleEnum.ROLE_HOST);
        AccommodationStaff staff = new AccommodationStaff();
        staff.setAccommodation(acc);
        staff.setUser(mgr);
        staff.setRole(AccommodationStaffRoleEnum.ROLE_MANAGER);
        staff.setStatus(StatusEnum.ACTIVE);
        mgr.setAccommodationStaffs(List.of(staff));

        UserAuthProvider mgrAuth = new UserAuthProvider();
        mgrAuth.setProviderUserId("mgr@test.com");
        mgrAuth.setUser(mgr);

        RoomType rt = new RoomType();
        rt.setRoomtypeId(100L);
        rt.setAccommodation(acc);
        Room r = new Room();
        r.setRoomId(1001L);
        r.setRoomType(rt);
        rt.setRooms(List.of(r));

        RoomTypeService rtService = new RoomTypeService(
                roomTypeRepository, userAuthProviderRepository, accommodationRepository, fileUploadService);
        ReflectionTestUtils.setField(rtService, "bookingRepository", bookingRepository);

        when(userAuthProviderRepository.findByProviderUserId("mgr@test.com")).thenReturn(Optional.of(mgrAuth));
        when(roomTypeRepository.findById(100L)).thenReturn(Optional.of(rt));
        when(bookingRepository.existsActiveBookingByRoomTypeId(100L)).thenReturn(true);
        when(bookingRepository.existsActiveBookingByRoomIds(List.of(1001L))).thenReturn(true);

        ConflictException rtEx = assertThrows(ConflictException.class,
                () -> rtService.deleteRoomType("mgr@test.com", 100L));
        assertEquals("DELETE_CONFLICT_LINKED_DATA", rtEx.getErrorCode());

        ConflictException roomEx = assertThrows(ConflictException.class,
                () -> rtService.deleteRoomsFromRoomType("mgr@test.com", 100L, List.of(1001L)));
        assertEquals("DELETE_CONFLICT_LINKED_DATA", roomEx.getErrorCode());
    }
}

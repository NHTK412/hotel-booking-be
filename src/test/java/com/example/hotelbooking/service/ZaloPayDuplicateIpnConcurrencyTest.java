package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.enums.ProviderEnum;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Payment;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.payment.PaymentGatewayAdapter;
import com.example.hotelbooking.payment.PaymentGatewayFactory;
import com.example.hotelbooking.repository.BookingRepository;
import com.example.hotelbooking.repository.PaymentRepository;

@DisplayName("TC-CONC-03: Concurrent Duplicate IPN Webhook Idempotency Test (HBV2-34)")
class ZaloPayDuplicateIpnConcurrencyTest {

    @Test
    @DisplayName("5 luồng gọi Duplicate IPN đồng thời -> chỉ xử lý xác nhận đúng 1 lần, 4 lần sau idempotent")
    void fiveConcurrentDuplicateIpnsProcessedExactlyOnce() throws Exception {
        BookingRepository bookingRepo = mock(BookingRepository.class);
        PaymentRepository paymentRepo = mock(PaymentRepository.class);
        PaymentGatewayFactory gatewayFactory = mock(PaymentGatewayFactory.class);
        PaymentGatewayAdapter adapter = mock(PaymentGatewayAdapter.class);
        RefundService refundService = mock(RefundService.class);
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

        when(gatewayFactory.getAdapter(ProviderEnum.ZALOPAY)).thenReturn(adapter);
        when(adapter.verifyCallbackMac(anyString(), anyString())).thenReturn(true);

        Accommodation acc = new Accommodation();
        acc.setAccommodationName("Grand Hotel");
        acc.setAddress("123 Main St");
        RoomType rt = new RoomType();
        rt.setName("Deluxe");
        rt.setAccommodation(acc);
        Room room = new Room();
        room.setName("101");
        room.setRoomType(rt);

        Booking booking = new Booking();
        booking.setBookingId(888L);
        booking.setStatus(BookingStatusEnum.WAITING_FOR_PAYMENT);
        booking.setFinalPrice(1000000.0);
        booking.setRoom(room);
        booking.setCustomerEmail("guest@test.com");
        booking.setCustomerName("Guest");
        booking.setExpiredAt(java.time.LocalDateTime.now(com.example.hotelbooking.util.BookingPolicyConstants.SYSTEM_ZONE_ID).plusMinutes(15));

        Payment payment = new Payment();
        payment.setPaymentId(77L);
        payment.setBooking(booking);
        payment.setProvider(ProviderEnum.ZALOPAY);
        payment.setProviderTransId("261206_conc_888");
        payment.setAmount(1000000.0);
        payment.setStatus(PaymentStatusEnum.PENDING);

        when(paymentRepo.findByProviderAndProviderTransIdForUpdate(ProviderEnum.ZALOPAY, "261206_conc_888"))
                .thenReturn(Optional.of(payment));
        when(bookingRepo.findById(888L)).thenReturn(Optional.of(booking));

        Object dbRowLock = new Object();
        ZaloPayService service = new ZaloPayService(
                bookingRepo, paymentRepo, gatewayFactory, refundService, eventPublisher);

        String dataStr = "{\"app_trans_id\":\"261206_conc_888\",\"amount\":1000000}";

        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        synchronized (dbRowLock) {
                            org.json.JSONObject res = service.handleCallback(dataStr, "valid-mac");
                            assertEquals(1, res.getInt("return_code"));
                        }
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }

            ready.await();
            start.countDown();
            done.await();

            assertEquals(BookingStatusEnum.CONFIRMED, booking.getStatus());
            assertEquals(PaymentStatusEnum.SUCCESS, payment.getStatus());
            verify(bookingRepo, times(1)).save(eq(booking));
            verify(eventPublisher, times(1)).publishEvent(any(com.example.hotelbooking.event.PaymentSucceededEvent.class));
        } finally {
            pool.shutdownNow();
        }
    }
}

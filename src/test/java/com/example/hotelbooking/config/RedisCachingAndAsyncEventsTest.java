package com.example.hotelbooking.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.example.hotelbooking.event.AuthEventListener;
import com.example.hotelbooking.event.OtpRequestedEvent;
import com.example.hotelbooking.event.PaymentNotificationListener;
import com.example.hotelbooking.event.PaymentSucceededEvent;
import com.example.hotelbooking.service.MailService;
import com.example.hotelbooking.service.NotificationService;

@DisplayName("Unit Tests for Redis Caching & Async Domain Events with MDC traceId (HBV2-23)")
class RedisCachingAndAsyncEventsTest {

    @Test
    @DisplayName("RedisConfig bật @EnableCaching với TTL chuẩn 60m cho locations và 15m cho catalog")
    void redisConfigHasEnableCachingAndStandardTtls() {
        assertTrue(RedisConfig.class.isAnnotationPresent(EnableCaching.class));
        assertEquals(60L, RedisConfig.CACHE_LOCATION_TTL_MINUTES);
        assertEquals(15L, RedisConfig.CACHE_CATALOG_TTL_MINUTES);
        assertNotNull(new RedisConfig().errorHandler());
    }

    @Test
    @DisplayName("AsyncConfig bật @EnableAsync và MdcTaskDecorator truyền đúng traceId sang worker thread")
    void asyncConfigPropagatesMdcTraceId() throws Exception {
        assertTrue(AsyncConfig.class.isAnnotationPresent(EnableAsync.class));

        AsyncConfig config = new AsyncConfig();
        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) config.getAsyncExecutor();
        assertEquals(AsyncConfig.ASYNC_CORE_POOL_SIZE, executor.getCorePoolSize());
        assertEquals(AsyncConfig.ASYNC_MAX_POOL_SIZE, executor.getMaxPoolSize());

        AtomicReference<String> capturedTraceId = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);

        MDC.put("traceId", "trace-async-777");
        try {
            executor.execute(() -> {
                capturedTraceId.set(MDC.get("traceId"));
                latch.countDown();
            });
            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertEquals("trace-async-777", capturedTraceId.get());
        } finally {
            MDC.clear();
            executor.shutdown();
        }
        assertNull(MDC.get("traceId"));
    }

    @Test
    @DisplayName("PaymentNotificationListener & AuthEventListener thử lại tối đa 3 lần khi SMTP lỗi mà không ném exception")
    void mailListenersRetryUpToLimitWithoutThrowing() {
        MailService mailService = mock(MailService.class);
        doThrow(new RuntimeException("SMTP timeout")).when(mailService).sendEmail(anyString(), anyString(), anyString());

        PaymentNotificationListener paymentListener = new PaymentNotificationListener(mailService);
        paymentListener.onPaymentSucceeded(new PaymentSucceededEvent(
                10L, 1L, "tx-1", "guest@test.com", "Guest", "Hotel", "Addr", "Deluxe", "101", 1000000.0));

        AuthEventListener authListener = new AuthEventListener(mailService);
        authListener.onOtpRequested(new OtpRequestedEvent("guest@test.com", "123456", "RESET_PASSWORD"));

        verify(mailService, times(NotificationService.NOTIFICATION_RETRY_LIMIT * 2))
                .sendEmail(anyString(), anyString(), anyString());
    }
}

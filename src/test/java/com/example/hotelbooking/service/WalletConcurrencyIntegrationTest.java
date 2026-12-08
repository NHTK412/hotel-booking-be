package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.example.hotelbooking.enums.WalletOwnerTypeEnum;
import com.example.hotelbooking.enums.WalletStatusEnum;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Wallet;
import com.example.hotelbooking.repository.WalletRepository;

@SpringBootTest
@DisplayName("Real MySQL Concurrency Test for Wallet FOR UPDATE Anti-Negative-Balance (HBV2-50)")
class WalletConcurrencyIntegrationTest {

    private static final long TEST_USER_ID = 999_888_777L;

    @Autowired
    private WalletService walletService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update(
                "DELETE wt FROM wallet_transactions wt JOIN wallets w ON wt.wallet_id = w.wallet_id "
                        + "WHERE w.owner_type = 'CUSTOMER' AND w.owner_id = ?",
                TEST_USER_ID);
        jdbcTemplate.update(
                "DELETE wr FROM withdrawal_requests wr JOIN wallets w ON wr.wallet_id = w.wallet_id "
                        + "WHERE w.owner_type = 'CUSTOMER' AND w.owner_id = ?",
                TEST_USER_ID);
        jdbcTemplate.update("DELETE FROM wallets WHERE owner_type = 'CUSTOMER' AND owner_id = ?", TEST_USER_ID);
    }

    @Test
    @DisplayName("10 luồng trừ 400.000đ đồng thời trên ví 1.000.000đ: đúng 2 thành công, 8 bị chặn, số dư còn 200.000đ")
    void concurrentWalletDebit_neverProducesNegativeBalance() throws Exception {
        cleanup();

        walletRepository.saveAndFlush(Wallet.builder()
                .ownerType(WalletOwnerTypeEnum.CUSTOMER)
                .ownerId(TEST_USER_ID)
                .availableBalance(new BigDecimal("1000000.00"))
                .pendingBalance(new BigDecimal("0.00"))
                .lockedBalance(new BigDecimal("0.00"))
                .currency("VND")
                .status(WalletStatusEnum.ACTIVE)
                .build());

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger insufficientCount = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            final long fakeBookingId = 800_000L + i;
            futures.add(executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    Booking b = new Booking();
                    b.setBookingId(fakeBookingId);
                    walletService.debitCustomerWalletForBooking(TEST_USER_ID, b, new BigDecimal("400000.00"));
                    successCount.incrementAndGet();
                } catch (ConflictException ex) {
                    if ("INSUFFICIENT_WALLET_BALANCE".equals(ex.getErrorCode())) {
                        insufficientCount.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        readyLatch.await();
        startLatch.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        Wallet reloaded = walletRepository.findByOwnerTypeAndOwnerId(WalletOwnerTypeEnum.CUSTOMER, TEST_USER_ID)
                .orElseThrow();

        assertEquals(2, successCount.get(), "Chỉ tối đa 2 giao dịch 400.000đ được thành công trên ví 1.000.000đ");
        assertEquals(8, insufficientCount.get(), "8 giao dịch còn lại phải bị chặn do thiếu số dư");
        assertEquals(new BigDecimal("200000.00"), reloaded.getAvailableBalance());
        assertTrue(reloaded.getAvailableBalance().compareTo(BigDecimal.ZERO) >= 0);
    }
}

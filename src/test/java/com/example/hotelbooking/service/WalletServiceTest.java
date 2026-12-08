package com.example.hotelbooking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.hotelbooking.dto.wallet.CommissionSettingDTO;
import com.example.hotelbooking.dto.wallet.CreateWithdrawalRequestDTO;
import com.example.hotelbooking.dto.wallet.WithdrawalRequestDTO;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.enums.WalletOwnerTypeEnum;
import com.example.hotelbooking.enums.WalletStatusEnum;
import com.example.hotelbooking.enums.WithdrawalStatusEnum;
import com.example.hotelbooking.exception.BadRequestException;
import com.example.hotelbooking.exception.ConflictException;
import com.example.hotelbooking.model.Accommodation;
import com.example.hotelbooking.model.Booking;
import com.example.hotelbooking.model.Room;
import com.example.hotelbooking.model.RoomType;
import com.example.hotelbooking.model.SystemSetting;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.model.Wallet;
import com.example.hotelbooking.model.WalletTransaction;
import com.example.hotelbooking.model.WithdrawalRequest;
import com.example.hotelbooking.repository.AccommodationRepository;
import com.example.hotelbooking.repository.SystemSettingRepository;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.repository.UserRepository;
import com.example.hotelbooking.repository.WalletRepository;
import com.example.hotelbooking.repository.WalletTransactionRepository;
import com.example.hotelbooking.repository.WithdrawalRequestRepository;

@DisplayName("Unit Tests for WalletService — Double-Entry Ledger, Escrow, Commission & Withdrawal (HBV2-50)")
class WalletServiceTest {

    private WalletRepository walletRepository;
    private WalletTransactionRepository walletTransactionRepository;
    private WithdrawalRequestRepository withdrawalRequestRepository;
    private SystemSettingRepository systemSettingRepository;
    private UserAuthProviderRepository userAuthProviderRepository;
    private AccommodationRepository accommodationRepository;
    private UserRepository userRepository;
    private WalletService walletService;

    @BeforeEach
    void setUp() {
        walletRepository = mock(WalletRepository.class);
        walletTransactionRepository = mock(WalletTransactionRepository.class);
        withdrawalRequestRepository = mock(WithdrawalRequestRepository.class);
        systemSettingRepository = mock(SystemSettingRepository.class);
        userAuthProviderRepository = mock(UserAuthProviderRepository.class);
        accommodationRepository = mock(AccommodationRepository.class);
        userRepository = mock(UserRepository.class);

        walletService = new WalletService(
                walletRepository,
                walletTransactionRepository,
                withdrawalRequestRepository,
                systemSettingRepository,
                userAuthProviderRepository,
                accommodationRepository,
                userRepository);
    }

    private Booking sampleBooking(Long bookingId, Long userId, Long accId, double finalPrice) {
        User user = new User();
        user.setId(userId);
        Accommodation acc = new Accommodation();
        acc.setAccommodationId(accId);
        acc.setAccommodationName("Hotel Test");
        RoomType rt = new RoomType();
        rt.setAccommodation(acc);
        Room room = new Room();
        room.setRoomType(rt);
        Booking b = new Booking();
        b.setBookingId(bookingId);
        b.setUser(user);
        b.setRoom(room);
        b.setFinalPrice(finalPrice);
        return b;
    }

    @Test
    @DisplayName("Escrow Settlement sau CHECKED_OUT trừ đúng % hoa hồng động và cộng vào Ví Sàn")
    void settleEscrowOnCheckout_deductsDynamicCommission_andCreditsPlatformWallet() {
        Booking booking = sampleBooking(200L, 1L, 10L, 1_000_000.0);

        Wallet accWallet = Wallet.builder()
                .walletId(1L)
                .ownerType(WalletOwnerTypeEnum.ACCOMMODATION)
                .ownerId(10L)
                .availableBalance(new BigDecimal("0.00"))
                .pendingBalance(new BigDecimal("1000000.00"))
                .lockedBalance(new BigDecimal("0.00"))
                .status(WalletStatusEnum.ACTIVE)
                .build();

        Wallet platformWallet = Wallet.builder()
                .walletId(2L)
                .ownerType(WalletOwnerTypeEnum.PLATFORM)
                .ownerId(0L)
                .availableBalance(new BigDecimal("0.00"))
                .pendingBalance(new BigDecimal("0.00"))
                .lockedBalance(new BigDecimal("0.00"))
                .status(WalletStatusEnum.ACTIVE)
                .build();

        when(walletTransactionRepository.existsByIdempotencyKey("ESCROW_HOLD_BOOKING_200")).thenReturn(true);
        when(walletTransactionRepository.existsByIdempotencyKey("ESCROW_RELEASE_BOOKING_200")).thenReturn(false);
        when(systemSettingRepository.findById(WalletService.SETTING_COMMISSION_KEY))
                .thenReturn(Optional.of(SystemSetting.builder()
                        .settingKey(WalletService.SETTING_COMMISSION_KEY)
                        .settingValue("12")
                        .build()));
        when(walletRepository.findByOwnerTypeAndOwnerIdForUpdate(WalletOwnerTypeEnum.ACCOMMODATION, 10L))
                .thenReturn(Optional.of(accWallet));
        when(walletRepository.findByOwnerTypeAndOwnerIdForUpdate(WalletOwnerTypeEnum.PLATFORM, 0L))
                .thenReturn(Optional.of(platformWallet));

        walletService.settleEscrowOnCheckout(booking);

        assertEquals(new BigDecimal("0.00"), accWallet.getPendingBalance());
        assertEquals(new BigDecimal("880000.00"), accWallet.getAvailableBalance());
        assertEquals(new BigDecimal("120000.00"), platformWallet.getAvailableBalance());
        verify(walletTransactionRepository, times(3)).save(any(WalletTransaction.class));
    }

    @Test
    @DisplayName("Thanh toán bằng Ví nội bộ trừ đúng số dư và chặn khi không đủ tiền")
    void debitCustomerWalletForBooking_succeedsAndBlocksInsufficientBalance() {
        Booking booking = sampleBooking(201L, 5L, 10L, 500_000.0);
        Wallet customerWallet = Wallet.builder()
                .walletId(3L)
                .ownerType(WalletOwnerTypeEnum.CUSTOMER)
                .ownerId(5L)
                .availableBalance(new BigDecimal("600000.00"))
                .pendingBalance(new BigDecimal("0.00"))
                .lockedBalance(new BigDecimal("0.00"))
                .status(WalletStatusEnum.ACTIVE)
                .build();

        when(walletTransactionRepository.existsByIdempotencyKey("WALLET_PAY_BOOKING_201")).thenReturn(false);
        when(walletRepository.findByOwnerTypeAndOwnerIdForUpdate(WalletOwnerTypeEnum.CUSTOMER, 5L))
                .thenReturn(Optional.of(customerWallet));

        walletService.debitCustomerWalletForBooking(5L, booking, new BigDecimal("500000.00"));
        assertEquals(new BigDecimal("100000.00"), customerWallet.getAvailableBalance());

        Booking booking2 = sampleBooking(202L, 5L, 10L, 300_000.0);
        when(walletTransactionRepository.existsByIdempotencyKey("WALLET_PAY_BOOKING_202")).thenReturn(false);
        assertThrows(ConflictException.class,
                () -> walletService.debitCustomerWalletForBooking(5L, booking2, new BigDecimal("300000.00")));
    }

    @Test
    @DisplayName("Rút tiền 2 bước: Tạo yêu cầu khóa locked_balance, Admin từ chối hoàn về available_balance")
    void withdrawalTwoStep_lockAndRejectUnlock() {
        User customer = new User();
        customer.setId(7L);
        customer.setName("Khách A");
        customer.setRole(UserRoleEnum.ROLE_CUSTOMER);
        UserAuthProvider customerAuth = new UserAuthProvider();
        customerAuth.setUser(customer);

        User admin = new User();
        admin.setId(99L);
        admin.setName("Admin");
        admin.setRole(UserRoleEnum.ROLE_ADMIN);
        UserAuthProvider adminAuth = new UserAuthProvider();
        adminAuth.setUser(admin);

        Wallet wallet = Wallet.builder()
                .walletId(70L)
                .ownerType(WalletOwnerTypeEnum.CUSTOMER)
                .ownerId(7L)
                .availableBalance(new BigDecimal("500000.00"))
                .pendingBalance(new BigDecimal("0.00"))
                .lockedBalance(new BigDecimal("0.00"))
                .status(WalletStatusEnum.ACTIVE)
                .build();

        when(userAuthProviderRepository.findByProviderUserId("cust-7")).thenReturn(Optional.of(customerAuth));
        when(userAuthProviderRepository.findByProviderUserId("admin-99")).thenReturn(Optional.of(adminAuth));
        when(walletRepository.findByOwnerTypeAndOwnerIdForUpdate(WalletOwnerTypeEnum.CUSTOMER, 7L))
                .thenReturn(Optional.of(wallet));
        when(walletRepository.findByIdForUpdate(70L)).thenReturn(Optional.of(wallet));
        when(userRepository.findById(7L)).thenReturn(Optional.of(customer));
        when(withdrawalRequestRepository.save(any(WithdrawalRequest.class))).thenAnswer(inv -> {
            WithdrawalRequest r = inv.getArgument(0);
            if (r.getWithdrawalId() == null) {
                r.setWithdrawalId(900L);
            }
            return r;
        });

        CreateWithdrawalRequestDTO createReq = new CreateWithdrawalRequestDTO();
        createReq.setAmount(new BigDecimal("200000"));
        createReq.setBankName("Vietcombank");
        createReq.setBankAccountNumber("0123456789");
        createReq.setBankAccountName("NGUYEN VAN A");

        WithdrawalRequestDTO created = walletService.createCustomerWithdrawal("cust-7", createReq);
        assertEquals(WithdrawalStatusEnum.PENDING.name(), created.getStatus());
        assertEquals(new BigDecimal("300000.00"), wallet.getAvailableBalance());
        assertEquals(new BigDecimal("200000.00"), wallet.getLockedBalance());

        WithdrawalRequest pendingEntity = WithdrawalRequest.builder()
                .withdrawalId(900L)
                .wallet(wallet)
                .requestedByUserId(7L)
                .amount(new BigDecimal("200000.00"))
                .bankName("Vietcombank")
                .bankAccountNumber("0123456789")
                .bankAccountName("NGUYEN VAN A")
                .status(WithdrawalStatusEnum.PENDING)
                .build();
        when(withdrawalRequestRepository.findByIdForUpdate(900L)).thenReturn(Optional.of(pendingEntity));

        WithdrawalRequestDTO rejected = walletService.rejectWithdrawal("admin-99", 900L, "Sai số tài khoản");
        assertEquals(WithdrawalStatusEnum.REJECTED.name(), rejected.getStatus());
        assertEquals(new BigDecimal("500000.00"), wallet.getAvailableBalance());
        assertEquals(new BigDecimal("0.00"), wallet.getLockedBalance());
    }

    @Test
    @DisplayName("Admin cập nhật hoa hồng sàn động hợp lệ và chặn ngoài biên 0% - 50%")
    void updateCommissionSetting_validatesRange() {
        User admin = new User();
        admin.setId(1L);
        admin.setRole(UserRoleEnum.ROLE_ADMIN);
        UserAuthProvider adminAuth = new UserAuthProvider();
        adminAuth.setUser(admin);

        when(userAuthProviderRepository.findByProviderUserId("admin-1")).thenReturn(Optional.of(adminAuth));
        when(systemSettingRepository.findById(WalletService.SETTING_COMMISSION_KEY)).thenReturn(Optional.empty());
        when(systemSettingRepository.save(any(SystemSetting.class))).thenAnswer(inv -> inv.getArgument(0));

        CommissionSettingDTO updated = walletService.updateCommissionSetting("admin-1", new BigDecimal("12.5"));
        assertEquals(new BigDecimal("12.50"), updated.getCommissionPercent());

        assertThrows(BadRequestException.class,
                () -> walletService.updateCommissionSetting("admin-1", new BigDecimal("55")));
        assertThrows(BadRequestException.class,
                () -> walletService.updateCommissionSetting("admin-1", new BigDecimal("-1")));
    }
}

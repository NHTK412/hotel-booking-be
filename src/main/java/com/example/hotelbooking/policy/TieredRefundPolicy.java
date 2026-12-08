package com.example.hotelbooking.policy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.stereotype.Component;

import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.statemachine.BookingStateMachine;

/**
 * Chính sách hoàn tiền theo bậc (Tiered Refund Policy) đọc chuẩn theo SRS Mục
 * 3.6.
 */
@Component
public class TieredRefundPolicy {

        public static final int FREE_CANCEL_BEFORE_HOURS = 48;
        public static final int PARTIAL_REFUND_BEFORE_HOURS = 24;
        public static final int PARTIAL_REFUND_PERCENT = 50;

        public record RefundCalculation(
                        int refundPercent,
                        BigDecimal refundAmount,
                        boolean requiresZeroRefundConfirmation,
                        String policyDescription) {
        }

        public RefundCalculation calculate(
                        BookingStatusEnum currentStatus,
                        BigDecimal paidAmount,
                        LocalDateTime checkInAt,
                        LocalDateTime cancelAt,
                        boolean canceledByHost) {

                BookingStateMachine.validateTransition(currentStatus, BookingStatusEnum.CANCELED);

                BigDecimal safePaid = paidAmount != null ? paidAmount.setScale(2, RoundingMode.HALF_UP)
                                : BigDecimal.ZERO;

                if (currentStatus == BookingStatusEnum.WAITING_FOR_PAYMENT) {
                        return new RefundCalculation(
                                        0,
                                        BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                                        false,
                                        "Đơn chưa thanh toán: hủy miễn phí và giải phóng phòng giữ chỗ.");
                }

                if (canceledByHost) {
                        return new RefundCalculation(
                                        100,
                                        safePaid,
                                        false,
                                        "Chủ khách sạn/Admin hủy đơn: hoàn tiền 100% bảo vệ khách hàng.");
                }

                long hoursBeforeCheckIn = (checkInAt != null && cancelAt != null)
                                ? Duration.between(cancelAt, checkInAt).toHours()
                                : 0L;

                if (hoursBeforeCheckIn >= FREE_CANCEL_BEFORE_HOURS) {
                        return new RefundCalculation(
                                        100,
                                        safePaid,
                                        false,
                                        "Hủy trước giờ nhận phòng >= 48 giờ: hoàn tiền 100%.");
                }

                if (hoursBeforeCheckIn >= PARTIAL_REFUND_BEFORE_HOURS) {
                        BigDecimal half = safePaid
                                        .multiply(BigDecimal.valueOf(PARTIAL_REFUND_PERCENT))
                                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                        return new RefundCalculation(
                                        PARTIAL_REFUND_PERCENT,
                                        half,
                                        false,
                                        "Hủy trước giờ nhận phòng từ 24 giờ đến < 48 giờ: hoàn tiền 50%.");
                }

                return new RefundCalculation(
                                0,
                                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                                true,
                                "Hủy muộn dưới 24 giờ trước giờ nhận phòng: không hoàn tiền (0%).");
        }
}

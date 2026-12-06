package com.example.hotelbooking.statemachine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.exception.ConflictException;

@DisplayName("Unit Tests for BookingStateMachine & PaymentStateMachine (HBV2-16)")
class StateMachineTest {

    @Test
    @DisplayName("BookingStateMachine: Cho phép đúng các chuyển đổi hợp lệ và ném 409 INVALID_STATE_TRANSITION với chuyển đổi cấm")
    void bookingStateMachine_validatesFullTransitionMatrix() {
        // Hợp lệ từ WAITING_FOR_PAYMENT
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.WAITING_FOR_PAYMENT, BookingStatusEnum.CONFIRMED));
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.WAITING_FOR_PAYMENT, BookingStatusEnum.EXPIRED));
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.WAITING_FOR_PAYMENT, BookingStatusEnum.CANCELED));
        // Cấm nhảy cóc từ WAITING_FOR_PAYMENT sang CHECKED_IN / CHECKED_OUT
        assertFalse(BookingStateMachine.canTransition(BookingStatusEnum.WAITING_FOR_PAYMENT, BookingStatusEnum.CHECKED_IN));
        assertFalse(BookingStateMachine.canTransition(BookingStatusEnum.WAITING_FOR_PAYMENT, BookingStatusEnum.CHECKED_OUT));

        // Hợp lệ từ CONFIRMED
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.CONFIRMED, BookingStatusEnum.CHECKED_IN));
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.CONFIRMED, BookingStatusEnum.CANCELED));
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.CONFIRMED, BookingStatusEnum.NO_SHOW));
        assertFalse(BookingStateMachine.canTransition(BookingStatusEnum.CONFIRMED, BookingStatusEnum.CHECKED_OUT));

        // Hợp lệ từ CHECKED_IN
        assertTrue(BookingStateMachine.canTransition(BookingStatusEnum.CHECKED_IN, BookingStatusEnum.CHECKED_OUT));
        assertFalse(BookingStateMachine.canTransition(BookingStatusEnum.CHECKED_IN, BookingStatusEnum.CANCELED));

        // Terminal states không được chuyển sang bất kỳ trạng thái nào khác
        for (BookingStatusEnum terminal : new BookingStatusEnum[] {
                BookingStatusEnum.CHECKED_OUT,
                BookingStatusEnum.EXPIRED,
                BookingStatusEnum.CANCELED,
                BookingStatusEnum.NO_SHOW
        }) {
            for (BookingStatusEnum target : BookingStatusEnum.values()) {
                assertFalse(BookingStateMachine.canTransition(terminal, target));
                ConflictException ex = assertThrows(ConflictException.class,
                        () -> BookingStateMachine.validateTransition(terminal, target));
                assertEquals("INVALID_STATE_TRANSITION", ex.getErrorCode());
            }
        }
    }

    @Test
    @DisplayName("PaymentStateMachine: Khóa chặt luồng PENDING -> SUCCESS/FAILED/REFUND_PENDING -> REFUNDED")
    void paymentStateMachine_validatesFullTransitionMatrix() {
        assertTrue(PaymentStateMachine.canTransition(PaymentStatusEnum.PENDING, PaymentStatusEnum.SUCCESS));
        assertTrue(PaymentStateMachine.canTransition(PaymentStatusEnum.PENDING, PaymentStatusEnum.FAILED));
        assertTrue(PaymentStateMachine.canTransition(PaymentStatusEnum.PENDING, PaymentStatusEnum.REFUND_PENDING));
        assertFalse(PaymentStateMachine.canTransition(PaymentStatusEnum.PENDING, PaymentStatusEnum.REFUNDED));

        assertTrue(PaymentStateMachine.canTransition(PaymentStatusEnum.SUCCESS, PaymentStatusEnum.REFUND_PENDING));
        assertFalse(PaymentStateMachine.canTransition(PaymentStatusEnum.SUCCESS, PaymentStatusEnum.FAILED));

        assertTrue(PaymentStateMachine.canTransition(PaymentStatusEnum.REFUND_PENDING, PaymentStatusEnum.REFUNDED));
        assertFalse(PaymentStateMachine.canTransition(PaymentStatusEnum.REFUND_PENDING, PaymentStatusEnum.SUCCESS));

        for (PaymentStatusEnum terminal : new PaymentStatusEnum[] { PaymentStatusEnum.FAILED, PaymentStatusEnum.REFUNDED }) {
            for (PaymentStatusEnum target : PaymentStatusEnum.values()) {
                assertFalse(PaymentStateMachine.canTransition(terminal, target));
                ConflictException ex = assertThrows(ConflictException.class,
                        () -> PaymentStateMachine.validateTransition(terminal, target));
                assertEquals("INVALID_STATE_TRANSITION", ex.getErrorCode());
            }
        }
    }
}

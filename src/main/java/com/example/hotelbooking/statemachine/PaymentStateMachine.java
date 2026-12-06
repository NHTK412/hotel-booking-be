package com.example.hotelbooking.statemachine;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import com.example.hotelbooking.enums.PaymentStatusEnum;
import com.example.hotelbooking.exception.ConflictException;

/**
 * State Machine khóa chặt mọi chuyển đổi trạng thái hợp lệ của Payment.
 */
public final class PaymentStateMachine {

    private static final Map<PaymentStatusEnum, Set<PaymentStatusEnum>> ALLOWED_TRANSITIONS =
            new EnumMap<>(PaymentStatusEnum.class);

    static {
        ALLOWED_TRANSITIONS.put(PaymentStatusEnum.PENDING,
                EnumSet.of(PaymentStatusEnum.SUCCESS, PaymentStatusEnum.FAILED, PaymentStatusEnum.REFUND_PENDING));
        ALLOWED_TRANSITIONS.put(PaymentStatusEnum.SUCCESS,
                EnumSet.of(PaymentStatusEnum.REFUND_PENDING));
        ALLOWED_TRANSITIONS.put(PaymentStatusEnum.REFUND_PENDING,
                EnumSet.of(PaymentStatusEnum.REFUNDED));
        ALLOWED_TRANSITIONS.put(PaymentStatusEnum.FAILED, EnumSet.noneOf(PaymentStatusEnum.class));
        ALLOWED_TRANSITIONS.put(PaymentStatusEnum.REFUNDED, EnumSet.noneOf(PaymentStatusEnum.class));
    }

    private PaymentStateMachine() {
    }

    public static boolean canTransition(PaymentStatusEnum from, PaymentStatusEnum to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(from, EnumSet.noneOf(PaymentStatusEnum.class)).contains(to);
    }

    public static void validateTransition(PaymentStatusEnum from, PaymentStatusEnum to) {
        if (!canTransition(from, to)) {
            throw new ConflictException("INVALID_STATE_TRANSITION",
                    "Không thể chuyển trạng thái giao dịch thanh toán từ '" + from + "' sang '" + to + "'.");
        }
    }
}

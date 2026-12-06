package com.example.hotelbooking.statemachine;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.exception.ConflictException;

/**
 * State Machine khóa chặt mọi chuyển đổi trạng thái hợp lệ của Booking (7 trạng thái).
 */
public final class BookingStateMachine {

    private static final Map<BookingStatusEnum, Set<BookingStatusEnum>> ALLOWED_TRANSITIONS =
            new EnumMap<>(BookingStatusEnum.class);

    static {
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.WAITING_FOR_PAYMENT,
                EnumSet.of(BookingStatusEnum.CONFIRMED, BookingStatusEnum.EXPIRED, BookingStatusEnum.CANCELED));
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.CONFIRMED,
                EnumSet.of(BookingStatusEnum.CHECKED_IN, BookingStatusEnum.CANCELED, BookingStatusEnum.NO_SHOW));
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.CHECKED_IN,
                EnumSet.of(BookingStatusEnum.CHECKED_OUT));
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.CHECKED_OUT, EnumSet.noneOf(BookingStatusEnum.class));
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.EXPIRED, EnumSet.noneOf(BookingStatusEnum.class));
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.CANCELED, EnumSet.noneOf(BookingStatusEnum.class));
        ALLOWED_TRANSITIONS.put(BookingStatusEnum.NO_SHOW, EnumSet.noneOf(BookingStatusEnum.class));
    }

    private BookingStateMachine() {
    }

    public static boolean canTransition(BookingStatusEnum from, BookingStatusEnum to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(from, EnumSet.noneOf(BookingStatusEnum.class)).contains(to);
    }

    public static void validateTransition(BookingStatusEnum from, BookingStatusEnum to) {
        if (!canTransition(from, to)) {
            throw new ConflictException("INVALID_STATE_TRANSITION",
                    "Không thể chuyển trạng thái đơn đặt phòng từ '" + from + "' sang '" + to + "'.");
        }
    }
}

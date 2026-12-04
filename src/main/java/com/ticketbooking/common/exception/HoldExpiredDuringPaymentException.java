package com.ticketbooking.common.exception;

public class HoldExpiredDuringPaymentException extends ConflictException {

    public HoldExpiredDuringPaymentException(String message) {
        super("HOLD_EXPIRED_REFUNDED", message);
    }
}

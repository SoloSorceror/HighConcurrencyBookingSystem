package com.ticketbooking.common.exception;

public class SeatConflictDuringConfirmationException extends ConflictException {

    public SeatConflictDuringConfirmationException(String message) {
        super("SEAT_CONFLICT_REFUNDED", message);
    }
}

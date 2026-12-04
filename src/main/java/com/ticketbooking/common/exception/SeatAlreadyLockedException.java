package com.ticketbooking.common.exception;

public class SeatAlreadyLockedException extends ConflictException {

    public SeatAlreadyLockedException(String message) {
        super("SEAT_ALREADY_LOCKED", message);
    }
}

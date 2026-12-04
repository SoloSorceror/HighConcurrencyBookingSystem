package com.ticketbooking.common.exception;

public class ActiveHoldExistsException extends ConflictException {

    public ActiveHoldExistsException(String message) {
        super("ACTIVE_HOLD_EXISTS", message);
    }
}

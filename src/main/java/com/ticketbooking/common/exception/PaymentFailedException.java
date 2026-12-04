package com.ticketbooking.common.exception;

import org.springframework.http.HttpStatus;

public class PaymentFailedException extends DomainException {

    public PaymentFailedException(String message) {
        super(HttpStatus.PAYMENT_REQUIRED, "PAYMENT_DECLINED", message);
    }
}

package com.ticketbooking.common.exception;

import org.springframework.http.HttpStatus;

public class PaymentGatewayUnavailableException extends DomainException {

    public PaymentGatewayUnavailableException(String message) {
        super(HttpStatus.BAD_GATEWAY, "PAYMENT_OUTCOME_UNKNOWN", message);
    }
}

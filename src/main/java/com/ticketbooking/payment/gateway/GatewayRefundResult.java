package com.ticketbooking.payment.gateway;

public record GatewayRefundResult(
        boolean success,
        String refundRef,
        String message
) {
}

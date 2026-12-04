package com.ticketbooking.payment.gateway;

public record GatewayChargeResult(
        GatewayStatus status,
        String gatewayRef,
        String message
) {
}

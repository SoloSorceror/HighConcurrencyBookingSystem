package com.ticketbooking.payment.gateway;

public record GatewayStatusResult(
        GatewayStatus status,
        String gatewayRef
) {
}

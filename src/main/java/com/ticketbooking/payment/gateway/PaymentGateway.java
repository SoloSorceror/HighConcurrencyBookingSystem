package com.ticketbooking.payment.gateway;

import java.math.BigDecimal;

public interface PaymentGateway {

    GatewayChargeResult charge(String idempotencyKey, BigDecimal amount, String provider, String testScenario);

    GatewayRefundResult refund(String gatewayRef, String refundIdempotencyKey, BigDecimal amount);

    GatewayStatusResult getStatus(String idempotencyKey);
}

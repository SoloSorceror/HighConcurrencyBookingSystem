package com.ticketbooking.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.entity.PaymentStatus;

import java.math.BigDecimal;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentSummaryDto(
        Long paymentId,
        String provider,
        PaymentStatus status,
        BigDecimal amount,
        String gatewayRef,
        String refundRef
) {
    public static PaymentSummaryDto from(Payment payment) {
        return new PaymentSummaryDto(
                payment.getId(),
                payment.getProvider(),
                payment.getStatus(),
                payment.getAmount(),
                payment.getGatewayRef(),
                payment.getRefundRef()
        );
    }
}

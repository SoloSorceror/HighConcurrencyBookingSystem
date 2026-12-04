package com.ticketbooking.notification.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingEventPayload(
        String eventId,
        String eventType,
        Long bookingId,
        String bookingCode,
        Long userId,
        String userEmail,
        Long showId,
        BigDecimal totalAmount,
        BigDecimal amount,
        String gatewayRef,
        String refundRef,
        Integer seatCount,
        String reason,
        String occurredAt
) {
}

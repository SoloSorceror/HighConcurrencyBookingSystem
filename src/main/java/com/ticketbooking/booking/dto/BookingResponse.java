package com.ticketbooking.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ticketbooking.booking.entity.BookingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record BookingResponse(
        Long bookingId,
        String bookingCode,
        Long showId,
        BookingStatus status,
        BigDecimal totalAmount,
        Instant uiExpiresAt,
        Instant hardExpiresAt,
        Instant createdAt,
        List<BookingSeatDto> seats,
        List<PaymentSummaryDto> payments,
        Boolean duplicatePaymentRefunded
) {
}

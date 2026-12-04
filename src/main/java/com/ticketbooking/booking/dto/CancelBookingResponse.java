package com.ticketbooking.booking.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ticketbooking.booking.entity.BookingStatus;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CancelBookingResponse(
        Long bookingId,
        String bookingCode,
        BookingStatus status,
        String refundStatus,
        String refundRef,
        String message
) {
}

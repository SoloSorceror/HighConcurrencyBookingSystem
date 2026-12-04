package com.ticketbooking.booking.dto;

import com.ticketbooking.booking.entity.BookingStatus;

public record ReleaseBookingResponse(
        Long bookingId,
        String bookingCode,
        BookingStatus status,
        String message
) {
}

package com.ticketbooking.booking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PayBookingRequest(
        @NotBlank(message = "Payment provider is required")
        @Size(max = 30, message = "Provider must not exceed 30 characters")
        String provider,

        String testScenario
) {
}

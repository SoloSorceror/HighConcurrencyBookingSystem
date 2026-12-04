package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.SeatType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SeatRowSpec(
        @NotBlank(message = "Row label is required")
        @Size(max = 10, message = "Row label must not exceed 10 characters")
        String rowLabel,

        @Min(value = 1, message = "Seat count must be at least 1")
        @Max(value = 50, message = "Seat count must not exceed 50")
        int seatCount,

        @NotNull(message = "Seat type is required")
        SeatType seatType
) {
}

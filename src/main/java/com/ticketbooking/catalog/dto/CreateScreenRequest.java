package com.ticketbooking.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateScreenRequest(
        @NotNull(message = "Theatre ID is required")
        Long theatreId,

        @NotBlank(message = "Screen name is required")
        @Size(max = 100, message = "Screen name must not exceed 100 characters")
        String name,

        @NotEmpty(message = "At least one seat row specification is required")
        List<@Valid SeatRowSpec> rows
) {
}

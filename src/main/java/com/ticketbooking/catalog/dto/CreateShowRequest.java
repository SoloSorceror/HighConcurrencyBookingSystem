package com.ticketbooking.catalog.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;

public record CreateShowRequest(
        @NotNull(message = "Movie ID is required")
        Long movieId,

        @NotNull(message = "Screen ID is required")
        Long screenId,

        @NotNull(message = "Start time is required")
        Instant startTime,

        @NotNull(message = "Regular price is required")
        @DecimalMin(value = "0.01", message = "Regular price must be greater than 0")
        BigDecimal regularPrice,

        @NotNull(message = "Premium price is required")
        @DecimalMin(value = "0.01", message = "Premium price must be greater than 0")
        BigDecimal premiumPrice,

        @NotNull(message = "Recliner price is required")
        @DecimalMin(value = "0.01", message = "Recliner price must be greater than 0")
        BigDecimal reclinerPrice
) {
}

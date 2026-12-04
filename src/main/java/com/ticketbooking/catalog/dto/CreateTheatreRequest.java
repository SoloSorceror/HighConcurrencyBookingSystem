package com.ticketbooking.catalog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateTheatreRequest(
        @NotNull(message = "City ID is required")
        Long cityId,

        @NotBlank(message = "Theatre name is required")
        @Size(max = 150, message = "Theatre name must not exceed 150 characters")
        String name,

        @NotBlank(message = "Address is required")
        @Size(max = 255, message = "Address must not exceed 255 characters")
        String address
) {
}

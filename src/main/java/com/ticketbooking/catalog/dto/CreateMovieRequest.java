package com.ticketbooking.catalog.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record CreateMovieRequest(
        @NotBlank(message = "Movie title is required")
        @Size(max = 200, message = "Title must not exceed 200 characters")
        String title,

        @NotBlank(message = "Language is required")
        @Size(max = 50, message = "Language must not exceed 50 characters")
        String language,

        @NotBlank(message = "Genre is required")
        @Size(max = 100, message = "Genre must not exceed 100 characters")
        String genre,

        @Min(value = 1, message = "Duration must be positive")
        @Max(value = 600, message = "Duration must not exceed 600 minutes")
        int durationMins,

        @NotNull(message = "Release date is required")
        LocalDate releaseDate
) {
}

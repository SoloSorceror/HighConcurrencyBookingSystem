package com.ticketbooking.catalog.dto;

import java.time.Instant;
import java.util.List;

public record SeatMapResponse(
        Long showId,
        Long movieId,
        String movieTitle,
        Instant startTime,
        List<SeatMapItemDto> seats
) {
}

package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.Show;
import com.ticketbooking.catalog.entity.ShowStatus;

import java.time.Instant;

public record ShowDto(
        Long id,
        Long movieId,
        String movieTitle,
        Long theatreId,
        String theatreName,
        Long screenId,
        String screenName,
        Instant startTime,
        Instant endTime,
        ShowStatus status
) {
    public static ShowDto from(Show show) {
        return new ShowDto(
                show.getId(),
                show.getMovie().getId(),
                show.getMovie().getTitle(),
                show.getScreen().getTheatre().getId(),
                show.getScreen().getTheatre().getName(),
                show.getScreen().getId(),
                show.getScreen().getName(),
                show.getStartTime(),
                show.getEndTime(),
                show.getStatus()
        );
    }
}

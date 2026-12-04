package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.Movie;

import java.time.LocalDate;

public record MovieDto(
        Long id,
        String title,
        String language,
        String genre,
        int durationMins,
        LocalDate releaseDate
) {
    public static MovieDto from(Movie movie) {
        return new MovieDto(
                movie.getId(),
                movie.getTitle(),
                movie.getLanguage(),
                movie.getGenre(),
                movie.getDurationMins(),
                movie.getReleaseDate()
        );
    }
}

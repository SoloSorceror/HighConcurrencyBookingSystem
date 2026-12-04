package com.ticketbooking.catalog.repository;

import com.ticketbooking.catalog.entity.Movie;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface MovieRepository extends JpaRepository<Movie, Long> {

    @Query("""
            SELECT DISTINCT s.movie
            FROM Show s
            WHERE s.screen.theatre.city.id = :cityId
              AND s.status = com.ticketbooking.catalog.entity.ShowStatus.ACTIVE
              AND s.startTime > :now
            ORDER BY s.movie.title ASC
            """)
    List<Movie> findActiveMoviesByCityId(@Param("cityId") Long cityId, @Param("now") Instant now);
}

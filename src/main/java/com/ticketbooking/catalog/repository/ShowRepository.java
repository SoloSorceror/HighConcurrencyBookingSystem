package com.ticketbooking.catalog.repository;

import com.ticketbooking.catalog.entity.Show;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ShowRepository extends JpaRepository<Show, Long> {

    @Query("""
            SELECT s
            FROM Show s
            JOIN FETCH s.movie m
            JOIN FETCH s.screen sc
            JOIN FETCH sc.theatre t
            WHERE s.id = :id
            """)
    Optional<Show> findWithDetailsById(@Param("id") Long id);

    @Query("""
            SELECT COUNT(s) > 0
            FROM Show s
            WHERE s.screen.id = :screenId
              AND s.status = com.ticketbooking.catalog.entity.ShowStatus.ACTIVE
              AND s.startTime < :endTime
              AND s.endTime > :startTime
            """)
    boolean existsOverlappingActiveShow(@Param("screenId") Long screenId,
                                        @Param("startTime") Instant startTime,
                                        @Param("endTime") Instant endTime);

    @Query("""
            SELECT s
            FROM Show s
            JOIN FETCH s.movie m
            JOIN FETCH s.screen sc
            JOIN FETCH sc.theatre t
            WHERE t.city.id = :cityId
              AND s.status = com.ticketbooking.catalog.entity.ShowStatus.ACTIVE
              AND s.startTime >= :dayStart
              AND s.startTime < :dayEnd
            ORDER BY s.startTime ASC
            """)
    List<Show> findActiveShowsByCityAndWindow(@Param("cityId") Long cityId,
                                              @Param("dayStart") Instant dayStart,
                                              @Param("dayEnd") Instant dayEnd);

    @Query("""
            SELECT s
            FROM Show s
            JOIN FETCH s.movie m
            JOIN FETCH s.screen sc
            JOIN FETCH sc.theatre t
            WHERE sc.id = :screenId
              AND s.status = com.ticketbooking.catalog.entity.ShowStatus.ACTIVE
              AND s.endTime > :fromTime
            ORDER BY s.startTime ASC
            """)
    List<Show> findActiveShowsByScreenIdFrom(@Param("screenId") Long screenId,
                                             @Param("fromTime") Instant fromTime);
}

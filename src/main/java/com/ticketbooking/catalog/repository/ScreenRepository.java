package com.ticketbooking.catalog.repository;

import com.ticketbooking.catalog.entity.Screen;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    boolean existsByTheatreIdAndNameIgnoreCase(Long theatreId, String name);

    List<Screen> findByTheatreIdOrderByNameAsc(Long theatreId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT sc FROM Screen sc WHERE sc.id = :id")
    Optional<Screen> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT sc
            FROM Screen sc
            JOIN FETCH sc.theatre t
            JOIN FETCH t.city
            WHERE sc.id = :id
            """)
    Optional<Screen> findWithTheatreAndCityById(@Param("id") Long id);
}

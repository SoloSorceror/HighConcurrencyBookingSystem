package com.ticketbooking.catalog.repository;

import com.ticketbooking.catalog.entity.ShowSeat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface ShowSeatRepository extends JpaRepository<ShowSeat, Long> {

    @Query("""
            SELECT ss
            FROM ShowSeat ss
            JOIN FETCH ss.seat s
            WHERE ss.show.id = :showId
            ORDER BY s.rowLabel ASC, s.seatNumber ASC
            """)
    List<ShowSeat> findAllByShowIdWithSeatOrdered(@Param("showId") Long showId);

    @Query("""
            SELECT ss
            FROM ShowSeat ss
            JOIN FETCH ss.seat s
            WHERE ss.show.id = :showId
              AND ss.id IN :ids
            ORDER BY ss.id ASC
            """)
    List<ShowSeat> findAllByShowIdAndIdInOrderByIdAsc(@Param("showId") Long showId, @Param("ids") List<Long> ids);

    @Modifying
    @Query(value = """
            INSERT INTO show_seats (show_id, seat_id, price, status, booking_id)
            SELECT :showId,
                   s.id,
                   CASE s.seat_type
                       WHEN 'REGULAR' THEN :regularPrice
                       WHEN 'PREMIUM' THEN :premiumPrice
                       WHEN 'RECLINER' THEN :reclinerPrice
                   END,
                   'AVAILABLE',
                   NULL
            FROM seats s
            WHERE s.screen_id = :screenId
            """, nativeQuery = true)
    int bulkGenerateShowSeats(@Param("showId") Long showId,
                              @Param("screenId") Long screenId,
                              @Param("regularPrice") BigDecimal regularPrice,
                              @Param("premiumPrice") BigDecimal premiumPrice,
                              @Param("reclinerPrice") BigDecimal reclinerPrice);

    @Modifying
    @Query("""
            UPDATE ShowSeat ss
            SET ss.status = com.ticketbooking.catalog.entity.ShowSeatStatus.BOOKED,
                ss.bookingId = :bookingId
            WHERE ss.id IN :sortedIds
              AND ss.status = com.ticketbooking.catalog.entity.ShowSeatStatus.AVAILABLE
            """)
    int markSeatsBooked(@Param("sortedIds") List<Long> sortedIds, @Param("bookingId") Long bookingId);

    @Modifying
    @Query("""
            UPDATE ShowSeat ss
            SET ss.status = com.ticketbooking.catalog.entity.ShowSeatStatus.AVAILABLE,
                ss.bookingId = NULL
            WHERE ss.bookingId = :bookingId
              AND ss.status = com.ticketbooking.catalog.entity.ShowSeatStatus.BOOKED
            """)
    int releaseBookedSeats(@Param("bookingId") Long bookingId);
}

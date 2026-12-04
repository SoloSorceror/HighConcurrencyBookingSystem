package com.ticketbooking.booking.repository;

import com.ticketbooking.booking.entity.Booking;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    List<Booking> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE bookings b
            SET b.status = 'RELEASED',
                b.expires_at = :now,
                b.updated_at = :now
            WHERE b.id = :bookingId
              AND b.user_id = :userId
              AND b.status = 'PENDING_PAYMENT'
              AND NOT EXISTS (
                  SELECT 1 FROM payments p
                  WHERE p.booking_id = b.id
                    AND p.status = 'INITIATED'
              )
            """, nativeQuery = true)
    int releaseHoldIfNoInitiatedPayment(@Param("bookingId") Long bookingId,
                                        @Param("userId") Long userId,
                                        @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Booking b
            SET b.status = com.ticketbooking.booking.entity.BookingStatus.CONFIRMED,
                b.updatedAt = :now
            WHERE b.id = :bookingId
              AND b.status = com.ticketbooking.booking.entity.BookingStatus.PENDING_PAYMENT
              AND b.expiresAt > :now
            """)
    int confirmIfPendingAndUnexpired(@Param("bookingId") Long bookingId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Booking b
            SET b.status = com.ticketbooking.booking.entity.BookingStatus.REFUNDED_LATE_PAYMENT,
                b.updatedAt = :now
            WHERE b.id = :bookingId
              AND b.status IN (
                  com.ticketbooking.booking.entity.BookingStatus.PENDING_PAYMENT,
                  com.ticketbooking.booking.entity.BookingStatus.EXPIRED,
                  com.ticketbooking.booking.entity.BookingStatus.RELEASED
              )
            """)
    int markRefundedLatePayment(@Param("bookingId") Long bookingId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Booking b
            SET b.status = com.ticketbooking.booking.entity.BookingStatus.CANCELLED,
                b.updatedAt = :now
            WHERE b.id = :bookingId
              AND b.userId = :userId
              AND b.status = com.ticketbooking.booking.entity.BookingStatus.CONFIRMED
            """)
    int claimCancellation(@Param("bookingId") Long bookingId,
                          @Param("userId") Long userId,
                          @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Booking b
            SET b.status = com.ticketbooking.booking.entity.BookingStatus.EXPIRED,
                b.updatedAt = :now
            WHERE b.status = com.ticketbooking.booking.entity.BookingStatus.PENDING_PAYMENT
              AND b.expiresAt < :now
            """)
    int expirePendingBookings(@Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Booking b
            SET b.status = com.ticketbooking.booking.entity.BookingStatus.EXPIRED,
                b.updatedAt = :now
            WHERE b.id = :bookingId
              AND b.status = com.ticketbooking.booking.entity.BookingStatus.PENDING_PAYMENT
            """)
    int markExpiredIfPending(@Param("bookingId") Long bookingId, @Param("now") Instant now);
}

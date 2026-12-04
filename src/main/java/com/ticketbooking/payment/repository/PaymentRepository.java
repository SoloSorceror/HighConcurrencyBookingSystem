package com.ticketbooking.payment.repository;

import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.entity.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    List<Payment> findByBookingIdOrderByCreatedAtAscIdAsc(Long bookingId);

    List<Payment> findByBookingIdInOrderByBookingIdAscCreatedAtAsc(List<Long> bookingIds);

    Optional<Payment> findFirstByBookingIdAndStatusOrderByIdDesc(Long bookingId, PaymentStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Payment p
            SET p.status = com.ticketbooking.payment.entity.PaymentStatus.FAILED,
                p.updatedAt = :now
            WHERE p.id = :paymentId
              AND p.status = com.ticketbooking.payment.entity.PaymentStatus.INITIATED
            """)
    int markFailed(@Param("paymentId") Long paymentId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Payment p
            SET p.status = com.ticketbooking.payment.entity.PaymentStatus.SUCCESS,
                p.gatewayRef = :gatewayRef,
                p.updatedAt = :now
            WHERE p.id = :paymentId
              AND p.status = com.ticketbooking.payment.entity.PaymentStatus.INITIATED
            """)
    int markSuccess(@Param("paymentId") Long paymentId,
                    @Param("gatewayRef") String gatewayRef,
                    @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Payment p
            SET p.status = com.ticketbooking.payment.entity.PaymentStatus.REFUNDED,
                p.gatewayRef = :gatewayRef,
                p.refundRef = :refundRef,
                p.updatedAt = :now
            WHERE p.id = :paymentId
              AND p.status IN (
                  com.ticketbooking.payment.entity.PaymentStatus.INITIATED,
                  com.ticketbooking.payment.entity.PaymentStatus.SUCCESS,
                  com.ticketbooking.payment.entity.PaymentStatus.FAILED
              )
            """)
    int markRefundedFromInitiatedOrSuccess(@Param("paymentId") Long paymentId,
                                           @Param("gatewayRef") String gatewayRef,
                                           @Param("refundRef") String refundRef,
                                           @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Payment p
            SET p.status = com.ticketbooking.payment.entity.PaymentStatus.REFUNDED,
                p.refundRef = :refundRef,
                p.updatedAt = :now
            WHERE p.id = :paymentId
              AND p.status = com.ticketbooking.payment.entity.PaymentStatus.SUCCESS
            """)
    int markRefundedFromSuccess(@Param("paymentId") Long paymentId,
                                @Param("refundRef") String refundRef,
                                @Param("now") Instant now);

    @Query("""
            SELECT p
            FROM Payment p
            JOIN Booking b ON b.id = p.bookingId
            WHERE p.status = com.ticketbooking.payment.entity.PaymentStatus.INITIATED
              AND b.expiresAt < :cutoff
            ORDER BY p.createdAt ASC, p.id ASC
            """)
    List<Payment> findStuckInitiatedPayments(@Param("cutoff") Instant cutoff);

    @Query("""
            SELECT p
            FROM Payment p
            JOIN Booking b ON b.id = p.bookingId
            WHERE p.status = com.ticketbooking.payment.entity.PaymentStatus.SUCCESS
              AND b.status = com.ticketbooking.booking.entity.BookingStatus.CANCELLED
              AND b.updatedAt < :cutoff
            ORDER BY b.updatedAt ASC, p.id ASC
            """)
    List<Payment> findPendingCancellationRefundPayments(@Param("cutoff") Instant cutoff);
}

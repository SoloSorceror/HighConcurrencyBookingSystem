package com.ticketbooking.payment.service;

import com.ticketbooking.auth.service.AuthService;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingSeat;
import com.ticketbooking.booking.entity.BookingStatus;
import com.ticketbooking.booking.repository.BookingRepository;
import com.ticketbooking.booking.repository.BookingSeatRepository;
import com.ticketbooking.catalog.service.ShowSeatInventoryService;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.exception.HoldExpiredDuringPaymentException;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import com.ticketbooking.common.exception.SeatConflictDuringConfirmationException;
import com.ticketbooking.common.outbox.OutboxService;
import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.entity.PaymentStatus;
import com.ticketbooking.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PaymentTxService {

    public enum InitiateType {
        NEW_INITIATED,
        ALREADY_CONFIRMED,
        REPLAY_IN_PROGRESS,
        REPLAY_SUCCESS,
        REPLAY_FAILED,
        REPLAY_REFUNDED
    }

    public record InitiateOutcome(
            InitiateType type,
            Booking booking,
            Payment payment
    ) {
    }

    public record RefundRecordOutcome(
            boolean bookingFlippedToRefunded,
            boolean bookingConfirmed
    ) {
    }

    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final PaymentRepository paymentRepository;
    private final ShowSeatInventoryService showSeatInventoryService;
    private final OutboxService outboxService;
    private final AuthService authService;

    @Transactional
    public InitiateOutcome initiatePaymentTx(Long bookingId,
                                             Long userId,
                                             String idempotencyKey,
                                             String provider,
                                             Instant now) {
        // Acquire booking row lock first so MVCC reads see all prior committed payments and serialize with /release.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .filter(b -> b.getUserId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("BOOKING_NOT_FOUND", "Booking not found: " + bookingId));

        Optional<Payment> existingOpt = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (existingOpt.isPresent()) {
            Payment existing = existingOpt.get();
            if (!existing.getBookingId().equals(bookingId)) {
                throw new ConflictException("IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency-Key has already been used for another booking");
            }
            InitiateType replayType = switch (existing.getStatus()) {
                case INITIATED -> InitiateType.REPLAY_IN_PROGRESS;
                case SUCCESS -> InitiateType.REPLAY_SUCCESS;
                case FAILED -> InitiateType.REPLAY_FAILED;
                case REFUNDED -> InitiateType.REPLAY_REFUNDED;
            };
            return new InitiateOutcome(replayType, booking, existing);
        }

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            return new InitiateOutcome(InitiateType.ALREADY_CONFIRMED, booking, null);
        }
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new ConflictException("HOLD_NOT_ACTIVE", "Booking is not awaiting payment: " + booking.getStatus());
        }
        if (!booking.getExpiresAt().isAfter(now)) {
            throw new ConflictException("HOLD_EXPIRED", "Booking hold has expired");
        }

        Payment payment = new Payment(
                bookingId,
                idempotencyKey,
                booking.getTotalAmount(),
                provider,
                PaymentStatus.INITIATED,
                now,
                now
        );
        try {
            Payment saved = paymentRepository.saveAndFlush(payment);
            return new InitiateOutcome(InitiateType.NEW_INITIATED, booking, saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("IDEMPOTENCY_KEY_CONFLICT",
                    "Idempotency-Key has already been used for another payment");
        }
    }

    @Transactional
    public void markPaymentFailedTx(Long paymentId, Instant now) {
        paymentRepository.markFailed(paymentId, now);
    }

    @Transactional
    public void markStuckPaymentFailedAndExpireBookingTx(Long bookingId, Long paymentId, Instant now) {
        paymentRepository.markFailed(paymentId, now);
        bookingRepository.markExpiredIfPending(bookingId, now);
    }

    @Transactional
    public void confirmBookingAtomicallyTx(Long bookingId, Long paymentId, String gatewayRef, Instant now) {
        int bookingRows = bookingRepository.confirmIfPendingAndUnexpired(bookingId, now);
        if (bookingRows == 0) {
            throw new HoldExpiredDuringPaymentException("Booking hold expired before payment confirmation");
        }

        List<Long> sortedSeatIds = bookingSeatRepository.findByBookingIdOrderByShowSeatIdAsc(bookingId).stream()
                .map(BookingSeat::getShowSeatId)
                .toList();
        int bookedSeats = showSeatInventoryService.markSeatsBooked(sortedSeatIds, bookingId);
        if (bookedSeats != sortedSeatIds.size()) {
            throw new SeatConflictDuringConfirmationException("One or more seats were claimed concurrently");
        }

        int paymentRows = paymentRepository.markSuccess(paymentId, gatewayRef, now);
        if (paymentRows != 1) {
            throw new IllegalStateException("Expected payment " + paymentId + " to transition from INITIATED to SUCCESS");
        }

        Booking booking = bookingRepository.findById(bookingId).orElseThrow();
        String userEmail = authService.getRequiredUserEmail(booking.getUserId());
        outboxService.recordBookingEvent(bookingId, "BOOKING_CONFIRMED", Map.of(
                "bookingCode", booking.getBookingCode(),
                "userId", booking.getUserId(),
                "userEmail", userEmail,
                "showId", booking.getShowId(),
                "totalAmount", booking.getTotalAmount(),
                "gatewayRef", gatewayRef,
                "seatCount", sortedSeatIds.size()
        ));
    }

    @Transactional
    public RefundRecordOutcome recordLateOrDuplicateRefundTx(Long bookingId,
                                                            Long paymentId,
                                                            String gatewayRef,
                                                            String refundRef,
                                                            Instant now) {
        int bookingRows = bookingRepository.markRefundedLatePayment(bookingId, now);
        int paymentRows = paymentRepository.markRefundedFromInitiatedOrSuccess(paymentId, gatewayRef, refundRef, now);

        Booking booking = bookingRepository.findById(bookingId).orElseThrow();
        if (bookingRows == 1 && paymentRows == 1) {
            String userEmail = authService.getRequiredUserEmail(booking.getUserId());
            outboxService.recordBookingEvent(bookingId, "BOOKING_REFUNDED", Map.of(
                    "bookingCode", booking.getBookingCode(),
                    "userId", booking.getUserId(),
                    "userEmail", userEmail,
                    "showId", booking.getShowId(),
                    "amount", booking.getTotalAmount(),
                    "gatewayRef", gatewayRef,
                    "refundRef", refundRef,
                    "reason", "HOLD_EXPIRED_OR_SEAT_CONFLICT"
            ));
        }

        return new RefundRecordOutcome(bookingRows == 1, booking.getStatus() == BookingStatus.CONFIRMED);
    }

    @Transactional
    public boolean completeCancellationRefundTx(Long bookingId, Long paymentId, String refundRef, Instant now) {
        int paymentRows = paymentRepository.markRefundedFromSuccess(paymentId, refundRef, now);
        if (paymentRows != 1) {
            return false;
        }

        Booking booking = bookingRepository.findById(bookingId).orElseThrow();
        Payment payment = paymentRepository.findById(paymentId).orElseThrow();
        String userEmail = authService.getRequiredUserEmail(booking.getUserId());
        outboxService.recordBookingEvent(bookingId, "BOOKING_CANCELLED", Map.of(
                "bookingCode", booking.getBookingCode(),
                "userId", booking.getUserId(),
                "userEmail", userEmail,
                "showId", booking.getShowId(),
                "amount", payment.getAmount(),
                "gatewayRef", payment.getGatewayRef(),
                "refundRef", refundRef
        ));
        return true;
    }
}

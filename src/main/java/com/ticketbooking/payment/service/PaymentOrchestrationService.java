package com.ticketbooking.payment.service;

import com.ticketbooking.booking.dto.BookingResponse;
import com.ticketbooking.booking.dto.PayBookingRequest;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingSeat;
import com.ticketbooking.booking.entity.BookingStatus;
import com.ticketbooking.booking.lock.RedisSeatLockService;
import com.ticketbooking.booking.repository.BookingSeatRepository;
import com.ticketbooking.booking.service.BookingQueryService;
import com.ticketbooking.common.exception.BadRequestException;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.exception.HoldExpiredDuringPaymentException;
import com.ticketbooking.common.exception.PaymentFailedException;
import com.ticketbooking.common.exception.PaymentGatewayUnavailableException;
import com.ticketbooking.common.exception.SeatConflictDuringConfirmationException;
import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.gateway.GatewayChargeResult;
import com.ticketbooking.payment.gateway.GatewayRefundResult;
import com.ticketbooking.payment.gateway.GatewayStatus;
import com.ticketbooking.payment.gateway.PaymentGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOrchestrationService {

    private final PaymentTxService paymentTxService;
    private final PaymentGateway paymentGateway;
    private final BookingQueryService bookingQueryService;
    private final BookingSeatRepository bookingSeatRepository;
    private final RedisSeatLockService redisSeatLockService;
    private final Clock clock;

    // Intentionally non-transactional: gateway HTTP/mock calls and Redis releases run strictly outside DB transactions.
    public BookingResponse payForBooking(Long bookingId,
                                         Long userId,
                                         String rawIdempotencyKey,
                                         PayBookingRequest request) {
        String idempotencyKey = validateIdempotencyKey(rawIdempotencyKey);
        Instant now = Instant.now(clock);

        PaymentTxService.InitiateOutcome initiated = paymentTxService.initiatePaymentTx(
                bookingId,
                userId,
                idempotencyKey,
                request.provider().trim(),
                now
        );

        switch (initiated.type()) {
            case ALREADY_CONFIRMED, REPLAY_SUCCESS -> {
                return bookingQueryService.buildBookingResponse(bookingId, null);
            }
            case REPLAY_IN_PROGRESS -> throw new ConflictException("PAYMENT_IN_PROGRESS",
                    "A payment with this Idempotency-Key is currently in progress");
            case REPLAY_FAILED -> throw new PaymentFailedException(
                    "Payment attempt with this Idempotency-Key was previously declined");
            case REPLAY_REFUNDED -> {
                if (initiated.booking().getStatus() == BookingStatus.CONFIRMED) {
                    return bookingQueryService.buildBookingResponse(bookingId, true);
                }
                throw new HoldExpiredDuringPaymentException(
                        "Payment was already refunded because the hold expired or seats conflicted");
            }
            case NEW_INITIATED -> {
                // Proceed to gateway call outside any DB transaction.
            }
        }

        Booking booking = initiated.booking();
        Payment payment = initiated.payment();

        GatewayChargeResult chargeResult;
        try {
            chargeResult = paymentGateway.charge(
                    payment.getIdempotencyKey(),
                    payment.getAmount(),
                    payment.getProvider(),
                    request.testScenario()
            );
        } catch (RuntimeException ex) {
            log.warn("Payment gateway error for bookingId={} paymentId={}: {}", bookingId, payment.getId(), ex.getMessage());
            throw new PaymentGatewayUnavailableException(
                    "Payment gateway did not respond; if you were charged, an automatic refund will be issued");
        }

        if (chargeResult.status() != GatewayStatus.SUCCESS) {
            paymentTxService.markPaymentFailedTx(payment.getId(), Instant.now(clock));
            throw new PaymentFailedException(chargeResult.message());
        }

        try {
            paymentTxService.confirmBookingAtomicallyTx(
                    bookingId,
                    payment.getId(),
                    chargeResult.gatewayRef(),
                    Instant.now(clock)
            );
            releaseRedisLocksBestEffort(booking);
            return bookingQueryService.buildBookingResponse(bookingId, null);
        } catch (HoldExpiredDuringPaymentException | SeatConflictDuringConfirmationException ex) {
            return compensateWithRefund(booking, payment, chargeResult.gatewayRef());
        }
    }

    private BookingResponse compensateWithRefund(Booking booking, Payment payment, String gatewayRef) {
        String refundKey = "refund-" + payment.getId();
        GatewayRefundResult refundResult = paymentGateway.refund(gatewayRef, refundKey, payment.getAmount());

        PaymentTxService.RefundRecordOutcome outcome = paymentTxService.recordLateOrDuplicateRefundTx(
                booking.getId(),
                payment.getId(),
                gatewayRef,
                refundResult.refundRef(),
                Instant.now(clock)
        );

        if (outcome.bookingConfirmed()) {
            return bookingQueryService.buildBookingResponse(booking.getId(), true);
        }

        releaseRedisLocksBestEffort(booking);
        throw new HoldExpiredDuringPaymentException(
                "Booking hold expired or seats conflicted during payment; automatic refund "
                        + refundResult.refundRef() + " issued");
    }

    private void releaseRedisLocksBestEffort(Booking booking) {
        List<Long> sortedSeatIds = bookingSeatRepository.findByBookingIdOrderByShowSeatIdAsc(booking.getId()).stream()
                .map(BookingSeat::getShowSeatId)
                .toList();
        redisSeatLockService.releaseLocksBestEffort(
                booking.getUserId(),
                booking.getShowId(),
                sortedSeatIds,
                booking.getIdempotencyKey()
        );
    }

    private String validateIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank() || rawKey.trim().length() > 100) {
            throw new BadRequestException("INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key header must be non-blank and at most 100 characters");
        }
        return rawKey.trim();
    }
}

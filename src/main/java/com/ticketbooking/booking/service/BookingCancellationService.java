package com.ticketbooking.booking.service;

import com.ticketbooking.booking.dto.CancelBookingResponse;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingStatus;
import com.ticketbooking.catalog.entity.Show;
import com.ticketbooking.catalog.service.ShowSeatInventoryService;
import com.ticketbooking.common.config.BookingProperties;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.entity.PaymentStatus;
import com.ticketbooking.payment.gateway.GatewayRefundResult;
import com.ticketbooking.payment.gateway.PaymentGateway;
import com.ticketbooking.payment.repository.PaymentRepository;
import com.ticketbooking.payment.service.PaymentTxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookingCancellationService {

    private final BookingQueryService bookingQueryService;
    private final ShowSeatInventoryService showSeatInventoryService;
    private final BookingTxService bookingTxService;
    private final PaymentTxService paymentTxService;
    private final PaymentRepository paymentRepository;
    private final PaymentGateway paymentGateway;
    private final BookingProperties bookingProperties;
    private final Clock clock;

    // Intentionally non-transactional: gateway refund call runs strictly between Tx #1 (claim) and Tx #2 (record refund).
    public CancelBookingResponse cancelBooking(Long bookingId, Long userId) {
        Booking booking = bookingQueryService.getOwnedBooking(bookingId, userId);

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return idempotentCancelResponse(booking);
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new ConflictException("BOOKING_NOT_CANCELLABLE",
                    "Only confirmed bookings can be cancelled (current status: " + booking.getStatus() + ")");
        }

        Show show = showSeatInventoryService.getShowById(booking.getShowId());
        Instant now = Instant.now(clock);
        Instant cutoff = now.plus(bookingProperties.cancellationCutoffMinutes(), ChronoUnit.MINUTES);
        if (!show.getStartTime().isAfter(cutoff)) {
            throw new ConflictException("CANCELLATION_WINDOW_CLOSED",
                    "Bookings cannot be cancelled within " + bookingProperties.cancellationCutoffMinutes() + " minutes of showtime");
        }

        Payment payment = paymentRepository.findFirstByBookingIdAndStatusOrderByIdDesc(bookingId, PaymentStatus.SUCCESS)
                .orElseThrow(() -> new ConflictException("BOOKING_NOT_CANCELLABLE", "No successful payment found for booking"));

        int claimed = bookingTxService.claimCancellationTx(bookingId, userId, now);
        if (claimed == 0) {
            Booking latest = bookingQueryService.getOwnedBooking(bookingId, userId);
            if (latest.getStatus() == BookingStatus.CANCELLED) {
                return idempotentCancelResponse(latest);
            }
            throw new ConflictException("BOOKING_NOT_CANCELLABLE",
                    "Booking could not be cancelled (current status: " + latest.getStatus() + ")");
        }

        return executeRefundAndRecord(booking, payment);
    }

    private CancelBookingResponse executeRefundAndRecord(Booking booking, Payment payment) {
        String refundKey = "refund-" + payment.getId();
        GatewayRefundResult refundResult;
        try {
            refundResult = paymentGateway.refund(payment.getGatewayRef(), refundKey, payment.getAmount());
        } catch (RuntimeException ex) {
            log.warn("Inline cancellation refund failed for bookingId={} paymentId={}; reconciler will retry: {}",
                    booking.getId(), payment.getId(), ex.getMessage());
            return new CancelBookingResponse(
                    booking.getId(),
                    booking.getBookingCode(),
                    BookingStatus.CANCELLED,
                    "PENDING",
                    null,
                    "Booking cancelled and seats freed; refund is pending automatic reconciliation"
            );
        }

        paymentTxService.completeCancellationRefundTx(
                booking.getId(),
                payment.getId(),
                refundResult.refundRef(),
                Instant.now(clock)
        );
        return new CancelBookingResponse(
                booking.getId(),
                booking.getBookingCode(),
                BookingStatus.CANCELLED,
                "REFUNDED",
                refundResult.refundRef(),
                "Booking cancelled and refund issued"
        );
    }

    private CancelBookingResponse idempotentCancelResponse(Booking booking) {
        return paymentRepository.findFirstByBookingIdAndStatusOrderByIdDesc(booking.getId(), PaymentStatus.REFUNDED)
                .map(p -> new CancelBookingResponse(
                        booking.getId(),
                        booking.getBookingCode(),
                        BookingStatus.CANCELLED,
                        "REFUNDED",
                        p.getRefundRef(),
                        "Booking was already cancelled"
                ))
                .orElseGet(() -> new CancelBookingResponse(
                        booking.getId(),
                        booking.getBookingCode(),
                        BookingStatus.CANCELLED,
                        "PENDING",
                        null,
                        "Booking was already cancelled; refund pending"
                ));
    }
}

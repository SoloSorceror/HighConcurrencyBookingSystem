package com.ticketbooking.booking.controller;

import com.ticketbooking.auth.security.AuthenticatedUser;
import com.ticketbooking.booking.dto.BookingResponse;
import com.ticketbooking.booking.dto.CancelBookingResponse;
import com.ticketbooking.booking.dto.HoldSeatsRequest;
import com.ticketbooking.booking.dto.PayBookingRequest;
import com.ticketbooking.booking.dto.ReleaseBookingResponse;
import com.ticketbooking.booking.service.BookingCancellationService;
import com.ticketbooking.booking.service.BookingHoldService;
import com.ticketbooking.booking.service.BookingQueryService;
import com.ticketbooking.booking.service.BookingReleaseService;
import com.ticketbooking.payment.service.PaymentOrchestrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
@Tag(name = "Bookings & Payments", description = "USER-only seat holds, hold release, payment, cancellation, and booking history")
@SecurityRequirement(name = "bearerAuth")
public class BookingController {

    private final BookingHoldService bookingHoldService;
    private final BookingReleaseService bookingReleaseService;
    private final PaymentOrchestrationService paymentOrchestrationService;
    private final BookingCancellationService bookingCancellationService;
    private final BookingQueryService bookingQueryService;

    @PostMapping("/hold")
    @Operation(summary = "Atomically lock seats in Redis and create a PENDING_PAYMENT hold")
    public ResponseEntity<BookingResponse> holdSeats(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody HoldSeatsRequest request) {
        BookingHoldService.HoldResult result = bookingHoldService.holdSeats(user.getUserId(), idempotencyKey, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.response());
    }

    @PostMapping("/{bookingId}/release")
    @Operation(summary = "Manually release an unpaid PENDING_PAYMENT hold and free seats immediately")
    public ResponseEntity<ReleaseBookingResponse> releaseHold(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long bookingId) {
        return ResponseEntity.ok(bookingReleaseService.releaseHold(bookingId, user.getUserId()));
    }

    @PostMapping("/{bookingId}/pay")
    @Operation(summary = "Pay for an active hold and confirm booking atomically (or auto-refund on expiry/conflict)")
    public ResponseEntity<BookingResponse> payForBooking(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long bookingId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PayBookingRequest request) {
        return ResponseEntity.ok(paymentOrchestrationService.payForBooking(
                bookingId, user.getUserId(), idempotencyKey, request));
    }

    @PostMapping("/{bookingId}/cancel")
    @Operation(summary = "Cancel a confirmed booking before showtime cutoff, free seats, and issue refund")
    public ResponseEntity<CancelBookingResponse> cancelBooking(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long bookingId) {
        return ResponseEntity.ok(bookingCancellationService.cancelBooking(bookingId, user.getUserId()));
    }

    @GetMapping("/my")
    @Operation(summary = "List current user's bookings newest first")
    public ResponseEntity<List<BookingResponse>> getMyBookings(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(bookingQueryService.getMyBookings(user.getUserId()));
    }

    @GetMapping("/{bookingId}")
    @Operation(summary = "Fetch single booking detail with seats and payment/refund references")
    public ResponseEntity<BookingResponse> getBooking(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long bookingId) {
        return ResponseEntity.ok(bookingQueryService.getBookingDetail(bookingId, user.getUserId()));
    }
}

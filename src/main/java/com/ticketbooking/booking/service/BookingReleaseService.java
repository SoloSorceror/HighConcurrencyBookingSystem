package com.ticketbooking.booking.service;

import com.ticketbooking.booking.dto.ReleaseBookingResponse;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingSeat;
import com.ticketbooking.booking.entity.BookingStatus;
import com.ticketbooking.booking.lock.RedisSeatLockService;
import com.ticketbooking.booking.repository.BookingRepository;
import com.ticketbooking.booking.repository.BookingSeatRepository;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookingReleaseService {

    private final BookingTxService bookingTxService;
    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final RedisSeatLockService redisSeatLockService;
    private final Clock clock;

    // Intentionally non-transactional: MySQL CAS commits before Redis locks are released.
    public ReleaseBookingResponse releaseHold(Long bookingId, Long userId) {
        Instant now = Instant.now(clock);
        int updated = bookingTxService.releaseHoldTx(bookingId, userId, now);

        Booking booking = bookingRepository.findById(bookingId)
                .filter(b -> b.getUserId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("BOOKING_NOT_FOUND", "Booking not found: " + bookingId));

        if (updated == 1) {
            releaseRedisLocks(booking);
            return new ReleaseBookingResponse(
                    booking.getId(),
                    booking.getBookingCode(),
                    BookingStatus.RELEASED,
                    "Hold released and seats are immediately available"
            );
        }

        if (booking.getStatus() == BookingStatus.RELEASED) {
            releaseRedisLocks(booking);
            return new ReleaseBookingResponse(
                    booking.getId(),
                    booking.getBookingCode(),
                    BookingStatus.RELEASED,
                    "Hold was already released"
            );
        }

        if (booking.getStatus() == BookingStatus.PENDING_PAYMENT) {
            throw new ConflictException("PAYMENT_IN_PROGRESS",
                    "Cannot release hold while a payment is currently in progress");
        }

        throw new ConflictException("HOLD_NOT_ACTIVE",
                "Only unpaid active holds can be released (current status: " + booking.getStatus() + ")");
    }

    private void releaseRedisLocks(Booking booking) {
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
}

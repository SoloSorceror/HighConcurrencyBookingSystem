package com.ticketbooking.booking.service;

import com.ticketbooking.booking.dto.BookingResponse;
import com.ticketbooking.booking.dto.HoldSeatsRequest;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.lock.RedisSeatLockService;
import com.ticketbooking.booking.repository.BookingRepository;
import com.ticketbooking.catalog.entity.ShowSeat;
import com.ticketbooking.catalog.entity.ShowSeatStatus;
import com.ticketbooking.catalog.service.ShowSeatInventoryService;
import com.ticketbooking.common.config.BookingProperties;
import com.ticketbooking.common.exception.ActiveHoldExistsException;
import com.ticketbooking.common.exception.BadRequestException;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.exception.SeatAlreadyLockedException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class BookingHoldService {

    public record HoldResult(BookingResponse response, boolean created) {
    }

    private final BookingRepository bookingRepository;
    private final BookingTxService bookingTxService;
    private final BookingQueryService bookingQueryService;
    private final ShowSeatInventoryService showSeatInventoryService;
    private final RedisSeatLockService redisSeatLockService;
    private final BookingProperties bookingProperties;
    private final Clock clock;

    // Intentionally non-transactional: Redis Lua locking and MySQL hold creation never overlap in one transaction.
    public HoldResult holdSeats(Long userId, String rawIdempotencyKey, HoldSeatsRequest request) {
        String idempotencyKey = validateIdempotencyKey(rawIdempotencyKey);

        Optional<Booking> existing = bookingRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
        if (existing.isPresent()) {
            return new HoldResult(bookingQueryService.buildBookingResponse(existing.get(), null), false);
        }

        List<Long> sortedSeatIds = validateAndSortSeatIds(request.showSeatIds());

        // Compute hold timestamps BEFORE acquiring Redis locks so Redis TTL >= hardExpiresAt.
        Instant now = Instant.now(clock);
        Instant hardExpiresAt = now.plusSeconds(bookingProperties.holdTtlSeconds());

        showSeatInventoryService.getActiveShowForBooking(request.showId(), now);
        List<ShowSeat> showSeats = showSeatInventoryService.getShowSeatsForHold(request.showId(), sortedSeatIds);
        for (ShowSeat seat : showSeats) {
            if (seat.getStatus() != ShowSeatStatus.AVAILABLE) {
                throw new ConflictException("SEAT_ALREADY_BOOKED", "One or more selected seats are already booked");
            }
        }

        RedisSeatLockService.AcquireResult lockResult = redisSeatLockService.acquireLocks(
                userId,
                request.showId(),
                sortedSeatIds,
                idempotencyKey,
                bookingProperties.holdTtlSeconds()
        );
        if (lockResult == RedisSeatLockService.AcquireResult.ACTIVE_HOLD_EXISTS) {
            throw new ActiveHoldExistsException(
                    "You already have an unpaid hold for this show. Pay for it or release it first.");
        }
        if (lockResult == RedisSeatLockService.AcquireResult.SEAT_ALREADY_LOCKED) {
            throw new SeatAlreadyLockedException("One or more selected seats are currently held by another user");
        }

        try {
            BookingTxService.CreatedHold created = bookingTxService.createHoldTx(
                    userId, request.showId(), sortedSeatIds, idempotencyKey, now, hardExpiresAt);
            return new HoldResult(
                    bookingQueryService.toResponse(created.booking(), created.seats(), List.of(), null),
                    true
            );
        } catch (DataIntegrityViolationException ex) {
            Optional<Booking> raced = bookingRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
            if (raced.isPresent()) {
                // Concurrent double-click won the insert; keep the winner's Redis locks intact.
                return new HoldResult(bookingQueryService.buildBookingResponse(raced.get(), null), false);
            }
            redisSeatLockService.releaseLocksBestEffort(userId, request.showId(), sortedSeatIds, idempotencyKey);
            throw ex;
        } catch (RuntimeException ex) {
            redisSeatLockService.releaseLocksBestEffort(userId, request.showId(), sortedSeatIds, idempotencyKey);
            throw ex;
        }
    }

    private String validateIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank() || rawKey.trim().length() > 100) {
            throw new BadRequestException("INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key header must be non-blank and at most 100 characters");
        }
        return rawKey.trim();
    }

    private List<Long> validateAndSortSeatIds(List<Long> rawSeatIds) {
        if (rawSeatIds == null || rawSeatIds.isEmpty()) {
            throw new BadRequestException("INVALID_SEAT_SELECTION", "At least 1 seat must be selected");
        }
        if (rawSeatIds.stream().anyMatch(Objects::isNull)) {
            throw new BadRequestException("INVALID_SEAT_SELECTION", "Seat IDs must not contain null values");
        }
        Set<Long> unique = new HashSet<>(rawSeatIds);
        if (unique.size() != rawSeatIds.size()) {
            throw new BadRequestException("INVALID_SEAT_SELECTION", "Duplicate seat IDs are not allowed");
        }
        if (unique.size() > bookingProperties.maxSeatsPerHold()) {
            throw new BadRequestException("INVALID_SEAT_SELECTION",
                    "Cannot hold more than " + bookingProperties.maxSeatsPerHold() + " seats in a single booking");
        }
        return unique.stream().sorted().toList();
    }
}

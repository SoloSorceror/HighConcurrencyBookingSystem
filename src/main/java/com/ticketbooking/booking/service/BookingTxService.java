package com.ticketbooking.booking.service;

import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingSeat;
import com.ticketbooking.booking.entity.BookingStatus;
import com.ticketbooking.booking.repository.BookingRepository;
import com.ticketbooking.booking.repository.BookingSeatRepository;
import com.ticketbooking.catalog.entity.ShowSeat;
import com.ticketbooking.catalog.entity.ShowSeatStatus;
import com.ticketbooking.catalog.service.ShowSeatInventoryService;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.util.BookingCodeGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookingTxService {

    public record CreatedHold(Booking booking, List<BookingSeat> seats) {
    }

    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final ShowSeatInventoryService showSeatInventoryService;
    private final BookingCodeGenerator bookingCodeGenerator;

    @Transactional
    public CreatedHold createHoldTx(Long userId,
                                    Long showId,
                                    List<Long> sortedShowSeatIds,
                                    String idempotencyKey,
                                    Instant now,
                                    Instant hardExpiresAt) {
        List<ShowSeat> showSeats = showSeatInventoryService.getShowSeatsForHold(showId, sortedShowSeatIds);
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (ShowSeat showSeat : showSeats) {
            if (showSeat.getStatus() != ShowSeatStatus.AVAILABLE) {
                throw new ConflictException("SEAT_ALREADY_BOOKED", "One or more selected seats are already booked");
            }
            totalAmount = totalAmount.add(showSeat.getPrice());
        }

        Booking booking = new Booking(
                bookingCodeGenerator.generate(),
                userId,
                showId,
                totalAmount,
                BookingStatus.PENDING_PAYMENT,
                hardExpiresAt,
                idempotencyKey,
                now,
                now
        );
        Booking savedBooking = bookingRepository.saveAndFlush(booking);

        List<BookingSeat> bookingSeats = showSeats.stream()
                .map(ss -> new BookingSeat(savedBooking.getId(), ss.getId(), ss.getPrice()))
                .toList();
        List<BookingSeat> savedSeats = bookingSeatRepository.saveAll(bookingSeats);
        return new CreatedHold(savedBooking, savedSeats);
    }

    @Transactional
    public int releaseHoldTx(Long bookingId, Long userId, Instant now) {
        return bookingRepository.releaseHoldIfNoInitiatedPayment(bookingId, userId, now);
    }

    @Transactional
    public int claimCancellationTx(Long bookingId, Long userId, Instant now) {
        int updated = bookingRepository.claimCancellation(bookingId, userId, now);
        if (updated == 1) {
            showSeatInventoryService.releaseBookedSeats(bookingId);
        }
        return updated;
    }
}

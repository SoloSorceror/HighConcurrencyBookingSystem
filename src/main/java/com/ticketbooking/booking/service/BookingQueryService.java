package com.ticketbooking.booking.service;

import com.ticketbooking.booking.dto.BookingResponse;
import com.ticketbooking.booking.dto.BookingSeatDto;
import com.ticketbooking.booking.dto.PaymentSummaryDto;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingSeat;
import com.ticketbooking.booking.repository.BookingRepository;
import com.ticketbooking.booking.repository.BookingSeatRepository;
import com.ticketbooking.common.config.BookingProperties;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BookingQueryService {

    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final PaymentRepository paymentRepository;
    private final BookingProperties bookingProperties;

    public List<BookingResponse> getMyBookings(Long userId) {
        List<Booking> bookings = bookingRepository.findByUserIdOrderByCreatedAtDescIdDesc(userId);
        if (bookings.isEmpty()) {
            return List.of();
        }
        List<Long> bookingIds = bookings.stream().map(Booking::getId).toList();

        Map<Long, List<BookingSeat>> seatsByBooking = bookingSeatRepository
                .findByBookingIdInOrderByBookingIdAscShowSeatIdAsc(bookingIds)
                .stream()
                .collect(Collectors.groupingBy(BookingSeat::getBookingId));

        Map<Long, List<Payment>> paymentsByBooking = paymentRepository
                .findByBookingIdInOrderByBookingIdAscCreatedAtAsc(bookingIds)
                .stream()
                .collect(Collectors.groupingBy(Payment::getBookingId));

        return bookings.stream()
                .map(b -> toResponse(
                        b,
                        seatsByBooking.getOrDefault(b.getId(), Collections.emptyList()),
                        paymentsByBooking.getOrDefault(b.getId(), Collections.emptyList()),
                        null
                ))
                .toList();
    }

    public BookingResponse getBookingDetail(Long bookingId, Long userId) {
        Booking booking = getOwnedBooking(bookingId, userId);
        return buildBookingResponse(booking, null);
    }

    public Booking getOwnedBooking(Long bookingId, Long userId) {
        return bookingRepository.findById(bookingId)
                .filter(b -> b.getUserId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("BOOKING_NOT_FOUND", "Booking not found: " + bookingId));
    }

    public BookingResponse buildBookingResponse(Long bookingId, Boolean duplicatePaymentRefunded) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("BOOKING_NOT_FOUND", "Booking not found: " + bookingId));
        return buildBookingResponse(booking, duplicatePaymentRefunded);
    }

    public BookingResponse buildBookingResponse(Booking booking, Boolean duplicatePaymentRefunded) {
        List<BookingSeat> seats = bookingSeatRepository.findByBookingIdOrderByShowSeatIdAsc(booking.getId());
        List<Payment> payments = paymentRepository.findByBookingIdOrderByCreatedAtAscIdAsc(booking.getId());
        return toResponse(booking, seats, payments, duplicatePaymentRefunded);
    }

    public BookingResponse toResponse(Booking booking,
                                      List<BookingSeat> seats,
                                      List<Payment> payments,
                                      Boolean duplicatePaymentRefunded) {
        Instant rawUiExpires = booking.getCreatedAt().plusSeconds(bookingProperties.uiCountdownSeconds());
        Instant uiExpiresAt = rawUiExpires.isAfter(booking.getExpiresAt()) ? booking.getExpiresAt() : rawUiExpires;

        List<BookingSeatDto> seatDtos = seats.stream()
                .map(bs -> new BookingSeatDto(bs.getShowSeatId(), bs.getPriceSnapshot()))
                .toList();
        List<PaymentSummaryDto> paymentDtos = payments.stream()
                .map(PaymentSummaryDto::from)
                .toList();

        return new BookingResponse(
                booking.getId(),
                booking.getBookingCode(),
                booking.getShowId(),
                booking.getStatus(),
                booking.getTotalAmount(),
                uiExpiresAt,
                booking.getExpiresAt(),
                booking.getCreatedAt(),
                seatDtos,
                paymentDtos,
                duplicatePaymentRefunded
        );
    }
}

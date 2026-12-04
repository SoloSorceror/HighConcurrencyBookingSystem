package com.ticketbooking.catalog.service;

import com.ticketbooking.catalog.entity.Show;
import com.ticketbooking.catalog.entity.ShowSeat;
import com.ticketbooking.catalog.entity.ShowStatus;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.ShowSeatRepository;
import com.ticketbooking.common.exception.BadRequestException;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Cross-module boundary exposing show validation and atomic show_seats updates to booking/payment modules.
 */
@Service
@RequiredArgsConstructor
public class ShowSeatInventoryService {

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;

    public Show getShowById(Long showId) {
        return showRepository.findWithDetailsById(showId)
                .orElseThrow(() -> new ResourceNotFoundException("SHOW_NOT_FOUND", "Show not found: " + showId));
    }

    public Show getActiveShowForBooking(Long showId, Instant now) {
        Show show = showRepository.findWithDetailsById(showId)
                .orElseThrow(() -> new ResourceNotFoundException("SHOW_NOT_FOUND", "Show not found: " + showId));
        if (show.getStatus() != ShowStatus.ACTIVE || !show.getStartTime().isAfter(now)) {
            throw new ConflictException("SHOW_NOT_BOOKABLE", "Show is no longer open for booking");
        }
        return show;
    }

    public List<ShowSeat> getShowSeatsForHold(Long showId, List<Long> sortedShowSeatIds) {
        List<ShowSeat> seats = showSeatRepository.findAllByShowIdAndIdInOrderByIdAsc(showId, sortedShowSeatIds);
        if (seats.size() != sortedShowSeatIds.size()) {
            throw new BadRequestException("INVALID_SEAT_SELECTION", "One or more seats do not belong to show " + showId);
        }
        return seats;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int markSeatsBooked(List<Long> sortedShowSeatIds, Long bookingId) {
        return showSeatRepository.markSeatsBooked(sortedShowSeatIds, bookingId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int releaseBookedSeats(Long bookingId) {
        return showSeatRepository.releaseBookedSeats(bookingId);
    }
}

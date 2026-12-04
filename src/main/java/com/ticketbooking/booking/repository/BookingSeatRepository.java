package com.ticketbooking.booking.repository;

import com.ticketbooking.booking.entity.BookingSeat;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingSeatRepository extends JpaRepository<BookingSeat, Long> {

    List<BookingSeat> findByBookingIdOrderByShowSeatIdAsc(Long bookingId);

    List<BookingSeat> findByBookingIdInOrderByBookingIdAscShowSeatIdAsc(List<Long> bookingIds);
}

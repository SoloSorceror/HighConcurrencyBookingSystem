package com.ticketbooking.booking.scheduler;

import com.ticketbooking.booking.repository.BookingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class BookingExpirySweeper {

    private final BookingRepository bookingRepository;
    private final Clock clock;

    @Transactional
    @Scheduled(fixedDelayString = "${app.scheduling.expiry-sweeper-delay-ms:30000}")
    public int sweepExpiredBookings() {
        int expired = bookingRepository.expirePendingBookings(Instant.now(clock));
        if (expired > 0) {
            log.info("Expired {} stale PENDING_PAYMENT bookings", expired);
        }
        return expired;
    }
}

package com.ticketbooking.catalog.service;

import com.ticketbooking.catalog.dto.SeatDisplayStatus;
import com.ticketbooking.catalog.dto.SeatMapItemDto;
import com.ticketbooking.catalog.dto.SeatMapResponse;
import com.ticketbooking.catalog.entity.Show;
import com.ticketbooking.catalog.entity.ShowSeat;
import com.ticketbooking.catalog.entity.ShowSeatStatus;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.ShowSeatRepository;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SeatMapService {

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final StringRedisTemplate redisTemplate;

    // Intentionally non-transactional: MySQL query finishes before the single batched Redis MGET.
    public SeatMapResponse getSeatMap(Long showId) {
        Show show = showRepository.findWithDetailsById(showId)
                .orElseThrow(() -> new ResourceNotFoundException("SHOW_NOT_FOUND", "Show not found: " + showId));

        List<ShowSeat> showSeats = showSeatRepository.findAllByShowIdWithSeatOrdered(showId);

        List<String> availableLockKeys = new ArrayList<>();
        for (ShowSeat showSeat : showSeats) {
            if (showSeat.getStatus() == ShowSeatStatus.AVAILABLE) {
                availableLockKeys.add(CatalogCacheKeys.seatLockKey(showId, showSeat.getId()));
            }
        }

        List<String> lockValues = availableLockKeys.isEmpty()
                ? Collections.emptyList()
                : redisTemplate.opsForValue().multiGet(availableLockKeys);

        List<SeatMapItemDto> items = new ArrayList<>(showSeats.size());
        int lockIdx = 0;
        for (ShowSeat showSeat : showSeats) {
            SeatDisplayStatus displayStatus;
            if (showSeat.getStatus() == ShowSeatStatus.BOOKED) {
                displayStatus = SeatDisplayStatus.BOOKED;
            } else {
                String lockValue = (lockValues != null && lockIdx < lockValues.size())
                        ? lockValues.get(lockIdx)
                        : null;
                lockIdx++;
                displayStatus = (lockValue != null) ? SeatDisplayStatus.LOCKED : SeatDisplayStatus.AVAILABLE;
            }

            items.add(new SeatMapItemDto(
                    showSeat.getId(),
                    showSeat.getSeat().getId(),
                    showSeat.getSeat().getRowLabel(),
                    showSeat.getSeat().getSeatNumber(),
                    showSeat.getSeat().getSeatType(),
                    showSeat.getPrice(),
                    displayStatus
            ));
        }

        return new SeatMapResponse(
                show.getId(),
                show.getMovie().getId(),
                show.getMovie().getTitle(),
                show.getStartTime(),
                items
        );
    }
}

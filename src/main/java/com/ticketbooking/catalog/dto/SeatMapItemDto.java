package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.SeatType;

import java.math.BigDecimal;

public record SeatMapItemDto(
        Long showSeatId,
        Long seatId,
        String rowLabel,
        int seatNumber,
        SeatType seatType,
        BigDecimal price,
        SeatDisplayStatus status
) {
}

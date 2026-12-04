package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.Screen;

public record ScreenDto(Long id, Long theatreId, String name, int totalSeats) {

    public static ScreenDto from(Screen screen) {
        return new ScreenDto(screen.getId(), screen.getTheatre().getId(), screen.getName(), screen.getTotalSeats());
    }
}

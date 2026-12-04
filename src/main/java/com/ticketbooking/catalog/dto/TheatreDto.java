package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.Theatre;

public record TheatreDto(Long id, Long cityId, String name, String address) {

    public static TheatreDto from(Theatre theatre) {
        return new TheatreDto(theatre.getId(), theatre.getCity().getId(), theatre.getName(), theatre.getAddress());
    }
}

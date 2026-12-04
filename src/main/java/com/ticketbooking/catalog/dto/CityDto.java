package com.ticketbooking.catalog.dto;

import com.ticketbooking.catalog.entity.City;

public record CityDto(Long id, String name, String state) {

    public static CityDto from(City city) {
        return new CityDto(city.getId(), city.getName(), city.getState());
    }
}

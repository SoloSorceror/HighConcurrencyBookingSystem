package com.ticketbooking.catalog.service;

import java.time.LocalDate;

public final class CatalogCacheKeys {

    public static final String CITIES_ALL = "cache:cities:all";

    private CatalogCacheKeys() {
    }

    public static String theatresByCity(Long cityId) {
        return "cache:theatres:city:" + cityId;
    }

    public static String moviesByCity(Long cityId) {
        return "cache:movies:city:" + cityId;
    }

    public static String showsByCityAndDate(Long cityId, LocalDate date) {
        return "cache:shows:city:" + cityId + ":date:" + date;
    }

    public static String seatLockKey(Long showId, Long showSeatId) {
        return "seat:lock:" + showId + ":" + showSeatId;
    }
}

package com.ticketbooking.catalog.controller;

import com.ticketbooking.catalog.dto.CityDto;
import com.ticketbooking.catalog.dto.MovieDto;
import com.ticketbooking.catalog.dto.SeatMapResponse;
import com.ticketbooking.catalog.dto.ShowDto;
import com.ticketbooking.catalog.dto.TheatreDto;
import com.ticketbooking.catalog.service.CatalogReadService;
import com.ticketbooking.catalog.service.SeatMapService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Public Catalog", description = "Public browse endpoints for cities, theatres, movies, shows, and live seat maps")
public class PublicCatalogController {

    private final CatalogReadService catalogReadService;
    private final SeatMapService seatMapService;

    @GetMapping("/cities")
    @Operation(summary = "List all cities")
    public ResponseEntity<List<CityDto>> getCities() {
        return ResponseEntity.ok(catalogReadService.getAllCities());
    }

    @GetMapping("/cities/{cityId}/theatres")
    @Operation(summary = "List theatres in a city")
    public ResponseEntity<List<TheatreDto>> getTheatresByCity(@PathVariable Long cityId) {
        return ResponseEntity.ok(catalogReadService.getTheatresByCity(cityId));
    }

    @GetMapping("/cities/{cityId}/movies")
    @Operation(summary = "List movies currently having active upcoming shows in a city")
    public ResponseEntity<List<MovieDto>> getMoviesByCity(@PathVariable Long cityId) {
        return ResponseEntity.ok(catalogReadService.getMoviesByCity(cityId));
    }

    @GetMapping("/shows")
    @Operation(summary = "Search active shows by city and UTC date, optionally filtered by movieId and/or theatreId")
    public ResponseEntity<List<ShowDto>> getShows(
            @RequestParam Long cityId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long movieId,
            @RequestParam(required = false) Long theatreId) {
        return ResponseEntity.ok(catalogReadService.getShows(cityId, date, movieId, theatreId));
    }

    @GetMapping("/shows/{showId}/seats")
    @Operation(summary = "Get real-time seat map merging MySQL ownership with Redis hold locks")
    public ResponseEntity<SeatMapResponse> getSeatMap(@PathVariable Long showId) {
        return ResponseEntity.ok(seatMapService.getSeatMap(showId));
    }
}

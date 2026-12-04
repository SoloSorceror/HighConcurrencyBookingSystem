package com.ticketbooking.catalog.controller;

import com.ticketbooking.catalog.dto.CityDto;
import com.ticketbooking.catalog.dto.CreateCityRequest;
import com.ticketbooking.catalog.dto.CreateMovieRequest;
import com.ticketbooking.catalog.dto.CreateScreenRequest;
import com.ticketbooking.catalog.dto.CreateShowRequest;
import com.ticketbooking.catalog.dto.CreateTheatreRequest;
import com.ticketbooking.catalog.dto.MovieDto;
import com.ticketbooking.catalog.dto.ScreenDto;
import com.ticketbooking.catalog.dto.ShowDto;
import com.ticketbooking.catalog.dto.TheatreDto;
import com.ticketbooking.catalog.service.AdminCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin Catalog", description = "ADMIN-only catalog provisioning endpoints")
@SecurityRequirement(name = "bearerAuth")
public class AdminCatalogController {

    private final AdminCatalogService adminCatalogService;

    @PostMapping("/cities")
    @Operation(summary = "Add a new city")
    public ResponseEntity<CityDto> createCity(@Valid @RequestBody CreateCityRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminCatalogService.createCity(request));
    }

    @PostMapping("/theatres")
    @Operation(summary = "Add a new theatre")
    public ResponseEntity<TheatreDto> createTheatre(@Valid @RequestBody CreateTheatreRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminCatalogService.createTheatre(request));
    }

    @PostMapping("/screens")
    @Operation(summary = "Add a screen and auto-generate its physical seat layout")
    public ResponseEntity<ScreenDto> createScreen(@Valid @RequestBody CreateScreenRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminCatalogService.createScreen(request));
    }

    @PostMapping("/movies")
    @Operation(summary = "Add a new movie")
    public ResponseEntity<MovieDto> createMovie(@Valid @RequestBody CreateMovieRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminCatalogService.createMovie(request));
    }

    @PostMapping("/shows")
    @Operation(summary = "Schedule a show and bulk-generate show seats with tier pricing")
    public ResponseEntity<ShowDto> createShow(@Valid @RequestBody CreateShowRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminCatalogService.createShow(request));
    }

    @GetMapping("/movies")
    @Operation(summary = "List all movies in the global catalog for admin scheduling")
    public ResponseEntity<List<MovieDto>> getAllMovies() {
        return ResponseEntity.ok(adminCatalogService.getAllMovies());
    }

    @GetMapping("/theatres/{theatreId}/screens")
    @Operation(summary = "List screens belonging to a theatre")
    public ResponseEntity<List<ScreenDto>> getScreensByTheatre(@PathVariable Long theatreId) {
        return ResponseEntity.ok(adminCatalogService.getScreensByTheatre(theatreId));
    }

    @GetMapping("/screens/{screenId}/shows")
    @Operation(summary = "List upcoming active shows scheduled on a screen")
    public ResponseEntity<List<ShowDto>> getUpcomingShowsByScreen(@PathVariable Long screenId) {
        return ResponseEntity.ok(adminCatalogService.getUpcomingShowsByScreen(screenId));
    }
}

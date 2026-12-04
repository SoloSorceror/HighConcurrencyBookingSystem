package com.ticketbooking.catalog.service;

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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminCatalogService {

    private final AdminCatalogTxService txService;
    private final StringRedisTemplate redisTemplate;

    // Intentionally non-transactional: Redis cache eviction runs only after MySQL commits.
    public CityDto createCity(CreateCityRequest request) {
        CityDto created = txService.createCityTx(request);
        evict(CatalogCacheKeys.CITIES_ALL);
        return created;
    }

    public TheatreDto createTheatre(CreateTheatreRequest request) {
        TheatreDto created = txService.createTheatreTx(request);
        evict(CatalogCacheKeys.theatresByCity(created.cityId()));
        return created;
    }

    public ScreenDto createScreen(CreateScreenRequest request) {
        return txService.createScreenTx(request);
    }

    public MovieDto createMovie(CreateMovieRequest request) {
        return txService.createMovieTx(request);
    }

    public ShowDto createShow(CreateShowRequest request) {
        AdminCatalogTxService.CreatedShowResult result = txService.createShowTx(request);
        evict(CatalogCacheKeys.moviesByCity(result.cityId()));
        evict(CatalogCacheKeys.showsByCityAndDate(result.cityId(), result.utcDate()));
        return result.show();
    }

    public List<MovieDto> getAllMovies() {
        return txService.getAllMoviesTx();
    }

    public List<ScreenDto> getScreensByTheatre(Long theatreId) {
        return txService.getScreensByTheatreTx(theatreId);
    }

    public List<ShowDto> getUpcomingShowsByScreen(Long screenId) {
        return txService.getUpcomingShowsByScreenTx(screenId);
    }

    private void evict(String key) {
        try {
            redisTemplate.delete(key);
        } catch (DataAccessException ex) {
            log.warn("Redis cache eviction failed for key {}: {}", key, ex.getMessage());
        }
    }
}

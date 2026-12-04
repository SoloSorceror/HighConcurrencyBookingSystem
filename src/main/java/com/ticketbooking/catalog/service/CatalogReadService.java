package com.ticketbooking.catalog.service;

import com.ticketbooking.catalog.dto.CityDto;
import com.ticketbooking.catalog.dto.MovieDto;
import com.ticketbooking.catalog.dto.ShowDto;
import com.ticketbooking.catalog.dto.TheatreDto;
import com.ticketbooking.catalog.repository.CityRepository;
import com.ticketbooking.catalog.repository.MovieRepository;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.TheatreRepository;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogReadService {

    private static final Duration CITIES_TTL = Duration.ofMinutes(30);
    private static final Duration THEATRES_TTL = Duration.ofMinutes(30);
    private static final Duration MOVIES_TTL = Duration.ofMinutes(15);
    private static final Duration SHOWS_TTL = Duration.ofMinutes(10);

    private static final TypeReference<List<CityDto>> CITY_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<TheatreDto>> THEATRE_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<MovieDto>> MOVIE_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<ShowDto>> SHOW_LIST_TYPE = new TypeReference<>() {};

    private final CityRepository cityRepository;
    private final TheatreRepository theatreRepository;
    private final MovieRepository movieRepository;
    private final ShowRepository showRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public List<CityDto> getAllCities() {
        return getOrLoad(CatalogCacheKeys.CITIES_ALL, CITIES_TTL, CITY_LIST_TYPE, () ->
                cityRepository.findAllByOrderByNameAsc().stream()
                        .map(CityDto::from)
                        .toList()
        );
    }

    public List<TheatreDto> getTheatresByCity(Long cityId) {
        return getOrLoad(CatalogCacheKeys.theatresByCity(cityId), THEATRES_TTL, THEATRE_LIST_TYPE, () -> {
            ensureCityExists(cityId);
            return theatreRepository.findByCityIdOrderByNameAsc(cityId).stream()
                    .map(TheatreDto::from)
                    .toList();
        });
    }

    public List<MovieDto> getMoviesByCity(Long cityId) {
        return getOrLoad(CatalogCacheKeys.moviesByCity(cityId), MOVIES_TTL, MOVIE_LIST_TYPE, () -> {
            ensureCityExists(cityId);
            return movieRepository.findActiveMoviesByCityId(cityId, Instant.now(clock)).stream()
                    .map(MovieDto::from)
                    .toList();
        });
    }

    public List<ShowDto> getShows(Long cityId, LocalDate date, Long movieId, Long theatreId) {
        List<ShowDto> cityDateShows = getOrLoad(
                CatalogCacheKeys.showsByCityAndDate(cityId, date),
                SHOWS_TTL,
                SHOW_LIST_TYPE,
                () -> {
                    ensureCityExists(cityId);
                    Instant dayStart = date.atStartOfDay(ZoneOffset.UTC).toInstant();
                    Instant dayEnd = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
                    return showRepository.findActiveShowsByCityAndWindow(cityId, dayStart, dayEnd).stream()
                            .map(ShowDto::from)
                            .toList();
                }
        );

        return cityDateShows.stream()
                .filter(show -> movieId == null || show.movieId().equals(movieId))
                .filter(show -> theatreId == null || show.theatreId().equals(theatreId))
                .toList();
    }

    private void ensureCityExists(Long cityId) {
        if (!cityRepository.existsById(cityId)) {
            throw new ResourceNotFoundException("CITY_NOT_FOUND", "City not found: " + cityId);
        }
    }

    private <T> T getOrLoad(String key, Duration ttl, TypeReference<T> typeRef, Supplier<T> loader) {
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return objectMapper.readValue(cached, typeRef);
            }
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Redis cache read skipped for key {}: {}", key, ex.getMessage());
        }

        T fresh = loader.get();

        try {
            String serialized = objectMapper.writeValueAsString(fresh);
            redisTemplate.opsForValue().set(key, serialized, ttl);
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Redis cache write skipped for key {}: {}", key, ex.getMessage());
        }

        return fresh;
    }
}

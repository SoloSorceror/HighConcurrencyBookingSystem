package com.ticketbooking.catalog.service;

import com.ticketbooking.catalog.dto.CityDto;
import com.ticketbooking.catalog.dto.CreateCityRequest;
import com.ticketbooking.catalog.dto.CreateMovieRequest;
import com.ticketbooking.catalog.dto.CreateScreenRequest;
import com.ticketbooking.catalog.dto.CreateShowRequest;
import com.ticketbooking.catalog.dto.CreateTheatreRequest;
import com.ticketbooking.catalog.dto.MovieDto;
import com.ticketbooking.catalog.dto.ScreenDto;
import com.ticketbooking.catalog.dto.SeatRowSpec;
import com.ticketbooking.catalog.dto.ShowDto;
import com.ticketbooking.catalog.dto.TheatreDto;
import com.ticketbooking.catalog.entity.City;
import com.ticketbooking.catalog.entity.Movie;
import com.ticketbooking.catalog.entity.Screen;
import com.ticketbooking.catalog.entity.Seat;
import com.ticketbooking.catalog.entity.Show;
import com.ticketbooking.catalog.entity.ShowStatus;
import com.ticketbooking.catalog.entity.Theatre;
import com.ticketbooking.catalog.repository.CityRepository;
import com.ticketbooking.catalog.repository.MovieRepository;
import com.ticketbooking.catalog.repository.ScreenRepository;
import com.ticketbooking.catalog.repository.SeatRepository;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.ShowSeatRepository;
import com.ticketbooking.catalog.repository.TheatreRepository;
import com.ticketbooking.common.exception.BadRequestException;
import com.ticketbooking.common.exception.ConflictException;
import com.ticketbooking.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AdminCatalogTxService {

    public record CreatedShowResult(ShowDto show, Long cityId, LocalDate utcDate) {
    }

    private final CityRepository cityRepository;
    private final TheatreRepository theatreRepository;
    private final ScreenRepository screenRepository;
    private final SeatRepository seatRepository;
    private final MovieRepository movieRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final Clock clock;

    @Transactional
    public CityDto createCityTx(CreateCityRequest request) {
        String name = request.name().trim();
        if (cityRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("CITY_ALREADY_EXISTS", "City already exists: " + name);
        }
        try {
            City saved = cityRepository.saveAndFlush(new City(name, request.state().trim(), Instant.now(clock)));
            return CityDto.from(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("CITY_ALREADY_EXISTS", "City already exists: " + name);
        }
    }

    @Transactional
    public TheatreDto createTheatreTx(CreateTheatreRequest request) {
        City city = cityRepository.findById(request.cityId())
                .orElseThrow(() -> new ResourceNotFoundException("CITY_NOT_FOUND", "City not found: " + request.cityId()));
        Theatre saved = theatreRepository.save(
                new Theatre(city, request.name().trim(), request.address().trim(), Instant.now(clock))
        );
        return TheatreDto.from(saved);
    }

    @Transactional
    public ScreenDto createScreenTx(CreateScreenRequest request) {
        Theatre theatre = theatreRepository.findById(request.theatreId())
                .orElseThrow(() -> new ResourceNotFoundException("THEATRE_NOT_FOUND", "Theatre not found: " + request.theatreId()));

        String screenName = request.name().trim();
        if (screenRepository.existsByTheatreIdAndNameIgnoreCase(theatre.getId(), screenName)) {
            throw new ConflictException("SCREEN_ALREADY_EXISTS", "Screen already exists in theatre: " + screenName);
        }

        Set<String> seenRows = new HashSet<>();
        int totalSeats = 0;
        for (SeatRowSpec row : request.rows()) {
            String normalizedRow = row.rowLabel().trim().toUpperCase(Locale.ROOT);
            if (!seenRows.add(normalizedRow)) {
                throw new BadRequestException("DUPLICATE_ROW_LABEL", "Duplicate row label: " + row.rowLabel());
            }
            totalSeats += row.seatCount();
        }

        Screen savedScreen = screenRepository.save(new Screen(theatre, screenName, totalSeats));

        List<Seat> physicalSeats = new ArrayList<>(totalSeats);
        for (SeatRowSpec row : request.rows()) {
            String normalizedRow = row.rowLabel().trim().toUpperCase(Locale.ROOT);
            for (int num = 1; num <= row.seatCount(); num++) {
                physicalSeats.add(new Seat(savedScreen, normalizedRow, num, row.seatType()));
            }
        }
        seatRepository.saveAll(physicalSeats);

        return ScreenDto.from(savedScreen);
    }

    @Transactional
    public MovieDto createMovieTx(CreateMovieRequest request) {
        Movie saved = movieRepository.save(new Movie(
                request.title().trim(),
                request.language().trim(),
                request.genre().trim(),
                request.durationMins(),
                request.releaseDate()
        ));
        return MovieDto.from(saved);
    }

    @Transactional
    public CreatedShowResult createShowTx(CreateShowRequest request) {
        Instant now = Instant.now(clock);
        if (!request.startTime().isAfter(now)) {
            throw new BadRequestException("INVALID_SHOW_TIME", "Show start time must be in the future");
        }

        Movie movie = movieRepository.findById(request.movieId())
                .orElseThrow(() -> new ResourceNotFoundException("MOVIE_NOT_FOUND", "Movie not found: " + request.movieId()));
        // Serialize concurrent show scheduling on the same physical screen before overlap check.
        screenRepository.findByIdForUpdate(request.screenId())
                .orElseThrow(() -> new ResourceNotFoundException("SCREEN_NOT_FOUND", "Screen not found: " + request.screenId()));
        Screen screen = screenRepository.findWithTheatreAndCityById(request.screenId())
                .orElseThrow(() -> new ResourceNotFoundException("SCREEN_NOT_FOUND", "Screen not found: " + request.screenId()));

        Instant endTime = request.startTime().plus(movie.getDurationMins(), ChronoUnit.MINUTES);
        if (showRepository.existsOverlappingActiveShow(screen.getId(), request.startTime(), endTime)) {
            throw new ConflictException("SHOW_TIME_OVERLAP", "Screen already has an overlapping active show");
        }

        Show savedShow = showRepository.save(
                new Show(movie, screen, request.startTime(), endTime, ShowStatus.ACTIVE, now)
        );
        showSeatRepository.bulkGenerateShowSeats(
                savedShow.getId(),
                screen.getId(),
                request.regularPrice(),
                request.premiumPrice(),
                request.reclinerPrice()
        );

        Long cityId = screen.getTheatre().getCity().getId();
        LocalDate utcDate = request.startTime().atZone(ZoneOffset.UTC).toLocalDate();
        return new CreatedShowResult(ShowDto.from(savedShow), cityId, utcDate);
    }

    @Transactional(readOnly = true)
    public List<MovieDto> getAllMoviesTx() {
        return movieRepository.findAll(Sort.by(Sort.Direction.DESC, "id")).stream()
                .map(MovieDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ScreenDto> getScreensByTheatreTx(Long theatreId) {
        if (!theatreRepository.existsById(theatreId)) {
            throw new ResourceNotFoundException("THEATRE_NOT_FOUND", "Theatre not found: " + theatreId);
        }
        return screenRepository.findByTheatreIdOrderByNameAsc(theatreId).stream()
                .map(ScreenDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ShowDto> getUpcomingShowsByScreenTx(Long screenId) {
        if (!screenRepository.existsById(screenId)) {
            throw new ResourceNotFoundException("SCREEN_NOT_FOUND", "Screen not found: " + screenId);
        }
        return showRepository.findActiveShowsByScreenIdFrom(screenId, Instant.now(clock)).stream()
                .map(ShowDto::from)
                .toList();
    }
}

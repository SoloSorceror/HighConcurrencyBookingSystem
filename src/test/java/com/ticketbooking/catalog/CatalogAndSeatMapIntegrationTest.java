package com.ticketbooking.catalog;

import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;
import com.ticketbooking.auth.repository.UserRepository;
import com.ticketbooking.catalog.entity.ShowSeat;
import com.ticketbooking.catalog.entity.ShowSeatStatus;
import com.ticketbooking.catalog.repository.CityRepository;
import com.ticketbooking.catalog.repository.MovieRepository;
import com.ticketbooking.catalog.repository.ScreenRepository;
import com.ticketbooking.catalog.repository.SeatRepository;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.ShowSeatRepository;
import com.ticketbooking.catalog.repository.TheatreRepository;
import com.ticketbooking.catalog.service.CatalogCacheKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogAndSeatMapIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("ticket_booking")
            .withUsername("ticket_user")
            .withPassword("ticket_pass")
            .withCommand("--default-time-zone=+00:00");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private CityRepository cityRepository;

    @Autowired
    private TheatreRepository theatreRepository;

    @Autowired
    private ScreenRepository screenRepository;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private ShowRepository showRepository;

    @Autowired
    private ShowSeatRepository showSeatRepository;

    @Autowired
    private Clock clock;

    private String adminToken;
    private String userToken;

    @BeforeEach
    void resetState() throws Exception {
        var connectionFactory = redisTemplate.getConnectionFactory();
        assertThat(connectionFactory).isNotNull();
        try (var conn = connectionFactory.getConnection()) {
            conn.serverCommands().flushAll();
        }

        showSeatRepository.deleteAllInBatch();
        showRepository.deleteAllInBatch();
        seatRepository.deleteAllInBatch();
        screenRepository.deleteAllInBatch();
        theatreRepository.deleteAllInBatch();
        cityRepository.deleteAllInBatch();
        movieRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();

        Instant now = Instant.now(clock);
        userRepository.saveAndFlush(new User("Admin", "admin@ticketbooking.com", passwordEncoder.encode("Admin@123"), Role.ADMIN, now));
        userRepository.saveAndFlush(new User("User", "user@example.com", passwordEncoder.encode("User@1234"), Role.USER, now));

        adminToken = loginAndGetToken("admin@ticketbooking.com", "Admin@123");
        userToken = loginAndGetToken("user@example.com", "User@1234");
    }

    @Test
    void adminProvisioningPublicBrowseFilteringAndRbacWorkEndToEnd() throws Exception {
        // USER cannot create catalog items -> 403 Forbidden
        mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Pune", "state": "Maharashtra"}
                                """))
                .andExpect(status().isForbidden());

        long cityId = createCity("Mumbai", "Maharashtra");
        long theatre1Id = createTheatre(cityId, "PVR Phoenix", "Lower Parel");
        long theatre2Id = createTheatre(cityId, "INOX Nariman", "Nariman Point");
        long screen1Id = createScreen(theatre1Id, "Audi 1");
        long screen2Id = createScreen(theatre2Id, "Audi 1");
        long movie1Id = createMovie("Interstellar", 160);
        long movie2Id = createMovie("Dune: Part Two", 150);

        // Verify physical seats were auto-generated (5 + 3 = 8 per screen)
        assertThat(seatRepository.findByScreenIdOrderByRowLabelAscSeatNumberAsc(screen1Id)).hasSize(8);

        Instant showTime1 = Instant.now(clock).plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant showTime2 = showTime1.plus(2, ChronoUnit.HOURS);
        LocalDate showDate = showTime1.atZone(ZoneOffset.UTC).toLocalDate();

        long show1Id = createShow(movie1Id, screen1Id, showTime1, "250.00", "400.00", "650.00");
        createShow(movie2Id, screen2Id, showTime2, "200.00", "350.00", "600.00");

        // Verify bulk INSERT ... SELECT generated 8 show_seats with exact tier prices
        List<ShowSeat> show1Seats = showSeatRepository.findAllByShowIdWithSeatOrdered(show1Id);
        assertThat(show1Seats).hasSize(8);
        assertThat(show1Seats.get(0).getPrice()).isEqualByComparingTo("250.00");
        assertThat(show1Seats.get(5).getPrice()).isEqualByComparingTo("400.00");

        // Public browse endpoints populate Redis caches
        mockMvc.perform(get("/api/v1/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Mumbai"));
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.CITIES_ALL)).isTrue();

        mockMvc.perform(get("/api/v1/cities/{cityId}/theatres", cityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.theatresByCity(cityId))).isTrue();

        mockMvc.perform(get("/api/v1/cities/{cityId}/movies", cityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.moviesByCity(cityId))).isTrue();

        // Full city + date search caches once, then filters in memory by movieId/theatreId
        mockMvc.perform(get("/api/v1/shows")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", showDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.showsByCityAndDate(cityId, showDate))).isTrue();

        mockMvc.perform(get("/api/v1/shows")
                        .param("cityId", String.valueOf(cityId))
                        .param("date", showDate.toString())
                        .param("movieId", String.valueOf(movie1Id))
                        .param("theatreId", String.valueOf(theatre1Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].movieTitle").value("Interstellar"));

        // Admin read endpoints return global movies, theatre screens, and screen schedule (and reject USER with 403)
        mockMvc.perform(get("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/admin/theatres/{theatreId}/screens", theatre1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/theatres/{theatreId}/screens", theatre1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(screen1Id))
                .andExpect(jsonPath("$[0].totalSeats").value(8));

        mockMvc.perform(get("/api/v1/admin/screens/{screenId}/shows", screen1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/screens/{screenId}/shows", screen1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(show1Id));
    }

    @Test
    void test10CacheEvictionOnAdminCityAndShowWrites() throws Exception {
        long mumbaiId = createCity("Mumbai", "Maharashtra");

        // Warm cities cache
        mockMvc.perform(get("/api/v1/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.CITIES_ALL)).isTrue();

        // Admin adds new city -> evicts cache:cities:all -> next GET returns both immediately
        createCity("Bengaluru", "Karnataka");
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.CITIES_ALL)).isFalse();

        mockMvc.perform(get("/api/v1/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Warm movies & shows caches for Mumbai before adding a show
        long theatreId = createTheatre(mumbaiId, "PVR Icon", "Andheri");
        long screenId = createScreen(theatreId, "IMAX");
        long movieId = createMovie("Inception", 148);
        Instant showTime = Instant.now(clock).plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        LocalDate showDate = showTime.atZone(ZoneOffset.UTC).toLocalDate();

        mockMvc.perform(get("/api/v1/cities/{cityId}/movies", mumbaiId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/v1/shows")
                        .param("cityId", String.valueOf(mumbaiId))
                        .param("date", showDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        assertThat(redisTemplate.hasKey(CatalogCacheKeys.moviesByCity(mumbaiId))).isTrue();
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.showsByCityAndDate(mumbaiId, showDate))).isTrue();

        // Creating show evicts both caches -> immediate visibility
        createShow(movieId, screenId, showTime, "250.00", "400.00", "650.00");
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.moviesByCity(mumbaiId))).isFalse();
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.showsByCityAndDate(mumbaiId, showDate))).isFalse();

        mockMvc.perform(get("/api/v1/cities/{cityId}/movies", mumbaiId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].title").value("Inception"));
        mockMvc.perform(get("/api/v1/shows")
                        .param("cityId", String.valueOf(mumbaiId))
                        .param("date", showDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void overlappingShowOnSameScreenIsRejectedWhileAdjacentShowSucceeds() throws Exception {
        long cityId = createCity("Delhi", "Delhi");
        long theatreId = createTheatre(cityId, "PVR Select", "Saket");
        long screenId = createScreen(theatreId, "Audi 2");
        long movieId = createMovie("Tenet", 150);

        Instant start1 = Instant.now(clock).plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        createShow(movieId, screenId, start1, "250.00", "400.00", "650.00");

        // Starts 60 mins after start1 (inside 150-min duration) -> 409 SHOW_TIME_OVERLAP
        Instant overlappingStart = start1.plus(60, ChronoUnit.MINUTES);
        mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "movieId": %d,
                                  "screenId": %d,
                                  "startTime": "%s",
                                  "regularPrice": 250.00,
                                  "premiumPrice": 400.00,
                                  "reclinerPrice": 650.00
                                }
                                """.formatted(movieId, screenId, overlappingStart)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("SHOW_TIME_OVERLAP"));

        // Starts exactly when first show ends (endTime == 150 mins) -> 201 Created
        Instant adjacentStart = start1.plus(150, ChronoUnit.MINUTES);
        createShow(movieId, screenId, adjacentStart, "250.00", "400.00", "650.00");
    }

    @Test
    void liveSeatMapMergesMysqlBookedAndRedisLockedInSingleBatch() throws Exception {
        long cityId = createCity("Hyderabad", "Telangana");
        long theatreId = createTheatre(cityId, "AMB Cinemas", "Gachibowli");
        long screenId = createScreen(theatreId, "Screen 1");
        long movieId = createMovie("RRR", 180);

        Instant start = Instant.now(clock).plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        long showId = createShow(movieId, screenId, start, "200.00", "350.00", "550.00");

        List<ShowSeat> seats = showSeatRepository.findAllByShowIdWithSeatOrdered(showId);
        assertThat(seats).hasSize(8);

        // Seat 0 -> LOCKED in Redis; Seat 1 -> BOOKED in MySQL; Seats 2..7 -> AVAILABLE
        ShowSeat lockedSeat = seats.get(0);
        ShowSeat bookedSeat = seats.get(1);
        redisTemplate.opsForValue().set(CatalogCacheKeys.seatLockKey(showId, lockedSeat.getId()), "99:test-key");
        bookedSeat.setStatus(ShowSeatStatus.BOOKED);
        showSeatRepository.saveAndFlush(bookedSeat);

        mockMvc.perform(get("/api/v1/shows/{showId}/seats", showId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showId").value(showId))
                .andExpect(jsonPath("$.seats.length()").value(8))
                .andExpect(jsonPath("$.seats[0].status").value("LOCKED"))
                .andExpect(jsonPath("$.seats[1].status").value("BOOKED"))
                .andExpect(jsonPath("$.seats[2].status").value("AVAILABLE"));

        // Mark all seats BOOKED -> MGET skipped safely without empty-list error
        seats.forEach(s -> s.setStatus(ShowSeatStatus.BOOKED));
        showSeatRepository.saveAllAndFlush(seats);

        mockMvc.perform(get("/api/v1/shows/{showId}/seats", showId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats[0].status").value("BOOKED"))
                .andExpect(jsonPath("$.seats[7].status").value("BOOKED"));
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("accessToken").asText();
    }

    private long createCity(String name, String state) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/cities")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "%s", "state": "%s"}
                                """.formatted(name, state)))
                .andExpect(status().isCreated())
                .andReturn();
        return readId(res);
    }

    private long createTheatre(long cityId, String name, String address) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/theatres")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cityId": %d, "name": "%s", "address": "%s"}
                                """.formatted(cityId, name, address)))
                .andExpect(status().isCreated())
                .andReturn();
        return readId(res);
    }

    private long createScreen(long theatreId, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/screens")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "theatreId": %d,
                                  "name": "%s",
                                  "rows": [
                                    {"rowLabel": "A", "seatCount": 5, "seatType": "REGULAR"},
                                    {"rowLabel": "B", "seatCount": 3, "seatType": "PREMIUM"}
                                  ]
                                }
                                """.formatted(theatreId, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return readId(res);
    }

    private long createMovie(String title, int durationMins) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/movies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "%s",
                                  "language": "English",
                                  "genre": "Action",
                                  "durationMins": %d,
                                  "releaseDate": "2025-01-15"
                                }
                                """.formatted(title, durationMins)))
                .andExpect(status().isCreated())
                .andReturn();
        return readId(res);
    }

    private long createShow(long movieId, long screenId, Instant startTime,
                            String regularPrice, String premiumPrice, String reclinerPrice) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/shows")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "movieId": %d,
                                  "screenId": %d,
                                  "startTime": "%s",
                                  "regularPrice": %s,
                                  "premiumPrice": %s,
                                  "reclinerPrice": %s
                                }
                                """.formatted(movieId, screenId, startTime, regularPrice, premiumPrice, reclinerPrice)))
                .andExpect(status().isCreated())
                .andReturn();
        return readId(res);
    }

    private long readId(MvcResult result) throws Exception {
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.path("id").asLong();
    }
}

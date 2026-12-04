package com.ticketbooking.booking;

import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;
import com.ticketbooking.auth.repository.UserRepository;
import com.ticketbooking.auth.security.JwtService;
import com.ticketbooking.booking.entity.Booking;
import com.ticketbooking.booking.entity.BookingStatus;
import com.ticketbooking.booking.lock.RedisSeatLockService;
import com.ticketbooking.booking.repository.BookingRepository;
import com.ticketbooking.booking.repository.BookingSeatRepository;
import com.ticketbooking.catalog.dto.CreateCityRequest;
import com.ticketbooking.catalog.dto.CreateMovieRequest;
import com.ticketbooking.catalog.dto.CreateScreenRequest;
import com.ticketbooking.catalog.dto.CreateShowRequest;
import com.ticketbooking.catalog.dto.CreateTheatreRequest;
import com.ticketbooking.catalog.dto.SeatRowSpec;
import com.ticketbooking.catalog.entity.SeatType;
import com.ticketbooking.catalog.entity.ShowSeat;
import com.ticketbooking.catalog.entity.ShowSeatStatus;
import com.ticketbooking.catalog.repository.CityRepository;
import com.ticketbooking.catalog.repository.MovieRepository;
import com.ticketbooking.catalog.repository.ScreenRepository;
import com.ticketbooking.catalog.repository.SeatRepository;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.ShowSeatRepository;
import com.ticketbooking.catalog.repository.TheatreRepository;
import com.ticketbooking.catalog.service.AdminCatalogService;
import com.ticketbooking.catalog.service.CatalogCacheKeys;
import com.ticketbooking.common.outbox.OutboxEvent;
import com.ticketbooking.common.outbox.OutboxRepository;
import com.ticketbooking.payment.entity.Payment;
import com.ticketbooking.payment.entity.PaymentStatus;
import com.ticketbooking.payment.gateway.MockPaymentGateway;
import com.ticketbooking.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.payment.mock.slow-delay-ms=1200"
)
@ActiveProfiles("test")
class BookingConcurrencyIntegrationTest {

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

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private AdminCatalogService adminCatalogService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private BookingSeatRepository bookingSeatRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private ShowSeatRepository showSeatRepository;

    @Autowired
    private ShowRepository showRepository;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private ScreenRepository screenRepository;

    @Autowired
    private TheatreRepository theatreRepository;

    @Autowired
    private CityRepository cityRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private MockPaymentGateway mockPaymentGateway;

    @Autowired
    private Clock clock;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private long show1Id;
    private long show2Id;
    private List<ShowSeat> show1Seats;
    private List<ShowSeat> show2Seats;

    @BeforeEach
    void setUp() throws Exception {
        var factory = redisTemplate.getConnectionFactory();
        assertThat(factory).isNotNull();
        try (var conn = factory.getConnection()) {
            conn.serverCommands().flushAll();
        }
        mockPaymentGateway.reset();

        outboxRepository.deleteAllInBatch();
        paymentRepository.deleteAllInBatch();
        bookingSeatRepository.deleteAllInBatch();
        showSeatRepository.deleteAllInBatch();
        bookingRepository.deleteAllInBatch();
        showRepository.deleteAllInBatch();
        seatRepository.deleteAllInBatch();
        screenRepository.deleteAllInBatch();
        theatreRepository.deleteAllInBatch();
        cityRepository.deleteAllInBatch();
        movieRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();

        var city = adminCatalogService.createCity(new CreateCityRequest("Mumbai", "Maharashtra"));
        var theatre = adminCatalogService.createTheatre(new CreateTheatreRequest(city.id(), "PVR Icon", "Andheri"));
        var screen1 = adminCatalogService.createScreen(new CreateScreenRequest(
                theatre.id(),
                "Audi 1",
                List.of(
                        new SeatRowSpec("A", 10, SeatType.REGULAR),
                        new SeatRowSpec("B", 4, SeatType.PREMIUM)
                )
        ));
        var screen2 = adminCatalogService.createScreen(new CreateScreenRequest(
                theatre.id(),
                "Audi 2",
                List.of(new SeatRowSpec("A", 4, SeatType.REGULAR))
        ));
        var movie = adminCatalogService.createMovie(new CreateMovieRequest(
                "Interstellar", "English", "Sci-Fi", 169, LocalDate.of(2025, 1, 1)));

        Instant start1 = Instant.now(clock).plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant start2 = start1.plus(4, ChronoUnit.HOURS);

        show1Id = adminCatalogService.createShow(new CreateShowRequest(
                movie.id(), screen1.id(), start1,
                new BigDecimal("250.00"), new BigDecimal("400.00"), new BigDecimal("650.00"))).id();
        show2Id = adminCatalogService.createShow(new CreateShowRequest(
                movie.id(), screen2.id(), start2,
                new BigDecimal("250.00"), new BigDecimal("400.00"), new BigDecimal("650.00"))).id();

        show1Seats = showSeatRepository.findAllByShowIdWithSeatOrdered(show1Id);
        show2Seats = showSeatRepository.findAllByShowIdWithSeatOrdered(show2Id);
    }

    @Test
    void test1_100ThreadSeatStampedeWithDistinctUsers() throws Exception {
        int threads = 100;
        List<String> tokens = createUsersAndTokens(threads);
        long targetSeatId = show1Seats.get(0).getId();

        List<HttpResponse<String>> responses = runConcurrently(threads, i ->
                postHold(tokens.get(i), UUID.randomUUID().toString(), show1Id, List.of(targetSeatId))
        );

        long created = responses.stream().filter(r -> r.statusCode() == 201).count();
        long conflicts = responses.stream().filter(r -> r.statusCode() == 409).count();

        assertThat(created).isEqualTo(1);
        assertThat(conflicts).isEqualTo(99);
        assertThat(bookingRepository.count()).isEqualTo(1);
    }

    @Test
    void test2_crossOrderMultiSeatDeadlockFree() throws Exception {
        List<String> tokens = createUsersAndTokens(2);
        long seat1 = show1Seats.get(0).getId();
        long seat2 = show1Seats.get(1).getId();

        CountDownLatch startGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> fA = pool.submit(() -> {
                startGate.await();
                return postHold(tokens.get(0), "key-user-a", show1Id, List.of(seat1, seat2));
            });
            Future<HttpResponse<String>> fB = pool.submit(() -> {
                startGate.await();
                return postHold(tokens.get(1), "key-user-b", show1Id, List.of(seat2, seat1));
            });
            startGate.countDown();

            HttpResponse<String> resA = fA.get();
            HttpResponse<String> resB = fB.get();

            List<Integer> statuses = List.of(resA.statusCode(), resB.statusCode());
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);

            List<User> users = userRepository.findAll();
            User winner = resA.statusCode() == 201 ? users.get(0) : users.get(1);
            User loser = resA.statusCode() == 201 ? users.get(1) : users.get(0);

            assertThat(redisTemplate.hasKey(RedisSeatLockService.userHoldKey(winner.getId(), show1Id))).isTrue();
            assertThat(redisTemplate.hasKey(RedisSeatLockService.userHoldKey(loser.getId(), show1Id))).isFalse();
            assertThat(redisTemplate.hasKey(CatalogCacheKeys.seatLockKey(show1Id, seat1))).isTrue();
            assertThat(redisTemplate.hasKey(CatalogCacheKeys.seatLockKey(show1Id, seat2))).isTrue();
        }
    }

    @Test
    void test4_doubleClickIdempotencyOnHoldAndPay() throws Exception {
        String token = createUsersAndTokens(1).get(0);
        long seatId = show1Seats.get(0).getId();
        String holdKey = "double-click-hold-" + UUID.randomUUID();

        List<HttpResponse<String>> holdResponses = runConcurrently(2, i ->
                postHold(token, holdKey, show1Id, List.of(seatId))
        );

        assertThat(holdResponses).allSatisfy(r -> assertThat(r.statusCode()).isIn(200, 201));
        assertThat(bookingRepository.count()).isEqualTo(1);
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.seatLockKey(show1Id, seatId))).isTrue();

        long bookingId = readJson(holdResponses.get(0).body()).path("bookingId").asLong();
        String payKey = "double-click-pay-" + UUID.randomUUID();

        List<HttpResponse<String>> payResponses = runConcurrently(2, i ->
                postPay(token, payKey, bookingId, "MOCK_UPI", "SLOW_SUCCESS")
        );

        assertThat(payResponses).anySatisfy(r -> assertThat(r.statusCode()).isEqualTo(200));
        assertThat(payResponses).allSatisfy(r -> assertThat(r.statusCode()).isIn(200, 409));
        assertThat(mockPaymentGateway.getChargeInvocationCount()).isEqualTo(1);

        // Replaying the same Idempotency-Key after completion returns 200 without re-invoking gateway
        HttpResponse<String> replay = postPay(token, payKey, bookingId, "MOCK_UPI", "SUCCESS");
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(readJson(replay.body()).path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(mockPaymentGateway.getChargeInvocationCount()).isEqualTo(1);
    }

    @Test
    void test14_antiHoardingAndSeatCountValidation() throws Exception {
        List<User> users = createUsers(1);
        User user = users.get(0);
        String token = jwtService.generateToken(user);

        // Validation: 0 seats, 11 seats, duplicate seat ID -> 400 INVALID_SEAT_SELECTION
        HttpResponse<String> zeroRes = postHold(token, UUID.randomUUID().toString(), show1Id, List.of());
        assertThat(zeroRes.statusCode()).isEqualTo(400);

        List<Long> elevenSeats = show1Seats.subList(0, 11).stream().map(ShowSeat::getId).toList();
        HttpResponse<String> elevenRes = postHold(token, UUID.randomUUID().toString(), show1Id, elevenSeats);
        assertThat(elevenRes.statusCode()).isEqualTo(400);
        assertThat(readJson(elevenRes.body()).path("errorCode").asText()).isEqualTo("INVALID_SEAT_SELECTION");

        long s0 = show1Seats.get(0).getId();
        HttpResponse<String> dupRes = postHold(token, UUID.randomUUID().toString(), show1Id, List.of(s0, s0));
        assertThat(dupRes.statusCode()).isEqualTo(400);
        assertThat(readJson(dupRes.body()).path("errorCode").asText()).isEqualTo("INVALID_SEAT_SELECTION");

        // Same user fires 10 concurrent holds on 10 distinct seats of show1 -> 1 succeeds, 9 get ACTIVE_HOLD_EXISTS
        List<HttpResponse<String>> hoardResponses = runConcurrently(10, i ->
                postHold(token, "hoard-" + i + "-" + UUID.randomUUID(), show1Id, List.of(show1Seats.get(i).getId()))
        );

        long succeeded = hoardResponses.stream().filter(r -> r.statusCode() == 201).count();
        long rejected = hoardResponses.stream()
                .filter(r -> r.statusCode() == 409 && "ACTIVE_HOLD_EXISTS".equals(readJson(r.body()).path("errorCode").asText()))
                .count();

        assertThat(succeeded).isEqualTo(1);
        assertThat(rejected).isEqualTo(9);

        long lockedSeatKeys = 0;
        for (int i = 0; i < 10; i++) {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(CatalogCacheKeys.seatLockKey(show1Id, show1Seats.get(i).getId())))) {
                lockedSeatKeys++;
            }
        }
        assertThat(lockedSeatKeys).isEqualTo(1);

        // Same user CAN hold seats for a DIFFERENT show at the same time
        HttpResponse<String> otherShowRes = postHold(
                token, UUID.randomUUID().toString(), show2Id, List.of(show2Seats.get(0).getId()));
        assertThat(otherShowRes.statusCode()).isEqualTo(201);
    }

    @Test
    void test15_manualHoldReleaseRePickAndInFlightPaymentBlock() throws Exception {
        User user = createUsers(1).get(0);
        String token = jwtService.generateToken(user);

        long s0 = show1Seats.get(0).getId();
        long s1 = show1Seats.get(1).getId();
        long s2 = show1Seats.get(2).getId();
        long s3 = show1Seats.get(3).getId();

        HttpResponse<String> holdRes = postHold(token, "hold-1", show1Id, List.of(s0, s1));
        assertThat(holdRes.statusCode()).isEqualTo(201);
        long booking1Id = readJson(holdRes.body()).path("bookingId").asLong();

        // Seat map shows s0, s1 LOCKED
        HttpResponse<String> mapLocked = get("/api/v1/shows/" + show1Id + "/seats", null);
        assertThat(readJson(mapLocked.body()).path("seats").get(0).path("status").asText()).isEqualTo("LOCKED");
        assertThat(readJson(mapLocked.body()).path("seats").get(1).path("status").asText()).isEqualTo("LOCKED");

        // Manual release -> 200 RELEASED, Redis keys gone, seat map AVAILABLE
        HttpResponse<String> releaseRes = postEmpty(token, "/api/v1/bookings/" + booking1Id + "/release");
        assertThat(releaseRes.statusCode()).isEqualTo(200);
        assertThat(readJson(releaseRes.body()).path("status").asText()).isEqualTo("RELEASED");
        assertThat(redisTemplate.hasKey(RedisSeatLockService.userHoldKey(user.getId(), show1Id))).isFalse();

        HttpResponse<String> mapAfterRelease = get("/api/v1/shows/" + show1Id + "/seats", null);
        assertThat(readJson(mapAfterRelease.body()).path("seats").get(0).path("status").asText()).isEqualTo("AVAILABLE");

        // Repeat release is idempotent (200)
        assertThat(postEmpty(token, "/api/v1/bookings/" + booking1Id + "/release").statusCode()).isEqualTo(200);

        // /pay on released booking -> 409 HOLD_NOT_ACTIVE
        HttpResponse<String> payReleased = postPay(token, "pay-released", booking1Id, "MOCK_UPI", "SUCCESS");
        assertThat(payReleased.statusCode()).isEqualTo(409);
        assertThat(readJson(payReleased.body()).path("errorCode").asText()).isEqualTo("HOLD_NOT_ACTIVE");

        // User can immediately re-pick different seats on the same show
        HttpResponse<String> hold2Res = postHold(token, "hold-2", show1Id, List.of(s2, s3));
        assertThat(hold2Res.statusCode()).isEqualTo(201);
        long booking2Id = readJson(hold2Res.body()).path("bookingId").asLong();

        // Start in-flight SLOW_SUCCESS payment, wait until INITIATED row appears, then attempt /release -> 409 PAYMENT_IN_PROGRESS
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> payFuture = pool.submit(() ->
                    postPay(token, "slow-pay-release-guard", booking2Id, "MOCK_CARD", "SLOW_SUCCESS"));

            awaitInitiatedPayment(booking2Id);

            HttpResponse<String> blockedRelease = postEmpty(token, "/api/v1/bookings/" + booking2Id + "/release");
            assertThat(blockedRelease.statusCode()).isEqualTo(409);
            assertThat(readJson(blockedRelease.body()).path("errorCode").asText()).isEqualTo("PAYMENT_IN_PROGRESS");

            HttpResponse<String> completedPay = payFuture.get();
            assertThat(completedPay.statusCode()).isEqualTo(200);
            assertThat(readJson(completedPay.body()).path("status").asText()).isEqualTo("CONFIRMED");
        }
    }

    @Test
    void test7_redisFlushCrashFallbackMysqlEnforcesSingleBooking() throws Exception {
        List<String> tokens = createUsersAndTokens(2);
        String tokenA = tokens.get(0);
        String tokenB = tokens.get(1);
        long seat0 = show1Seats.get(0).getId();

        // User A holds seat0 normally
        HttpResponse<String> holdARes = postHold(tokenA, "redis-flush-hold-a", show1Id, List.of(seat0));
        assertThat(holdARes.statusCode()).isEqualTo(201);
        long bookingAId = readJson(holdARes.body()).path("bookingId").asLong();

        // Simulate Redis crash/flush while bookingA still exists in MySQL
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();

        // User B also acquires a hold on seat0 because Redis lock keys were lost
        HttpResponse<String> holdBRes = postHold(tokenB, "redis-flush-hold-b", show1Id, List.of(seat0));
        assertThat(holdBRes.statusCode()).isEqualTo(201);
        long bookingBId = readJson(holdBRes.body()).path("bookingId").asLong();
        assertThat(bookingBId).isNotEqualTo(bookingAId);

        // Concurrent /pay calls race at MySQL CAS layer: exactly one wins, loser is auto-refunded
        CountDownLatch gate = new CountDownLatch(1);
        HttpResponse<String> payARes;
        HttpResponse<String> payBRes;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<HttpResponse<String>> payAFuture = pool.submit(() -> {
                gate.await();
                return postPay(tokenA, "redis-flush-pay-a", bookingAId, "MOCK_UPI", "SUCCESS");
            });
            Future<HttpResponse<String>> payBFuture = pool.submit(() -> {
                gate.await();
                return postPay(tokenB, "redis-flush-pay-b", bookingBId, "MOCK_UPI", "SUCCESS");
            });
            gate.countDown();
            payARes = payAFuture.get();
            payBRes = payBFuture.get();
        }

        assertThat(List.of(payARes.statusCode(), payBRes.statusCode()))
                .containsExactlyInAnyOrder(200, 409);

        long winnerId = payARes.statusCode() == 200 ? bookingAId : bookingBId;
        long loserId = payARes.statusCode() == 200 ? bookingBId : bookingAId;

        Booking winnerBooking = bookingRepository.findById(winnerId).orElseThrow();
        Booking loserBooking = bookingRepository.findById(loserId).orElseThrow();
        assertThat(winnerBooking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(loserBooking.getStatus()).isEqualTo(BookingStatus.REFUNDED_LATE_PAYMENT);

        ShowSeat seatAfterRace = showSeatRepository.findAllByShowIdWithSeatOrdered(show1Id).get(0);
        assertThat(seatAfterRace.getStatus()).isEqualTo(ShowSeatStatus.BOOKED);
        assertThat(seatAfterRace.getBookingId()).isEqualTo(winnerId);

        assertThat(paymentRepository.findFirstByBookingIdAndStatusOrderByIdDesc(winnerId, PaymentStatus.SUCCESS))
                .isPresent();
        Payment loserPayment = paymentRepository
                .findFirstByBookingIdAndStatusOrderByIdDesc(loserId, PaymentStatus.REFUNDED)
                .orElseThrow();
        assertThat(loserPayment.getRefundRef()).isNotBlank();
        assertThat(mockPaymentGateway.getUniqueRefundCount()).isEqualTo(1);

        assertThat(outboxRepository.findByAggregateIdOrderByIdAsc(winnerId))
                .extracting(OutboxEvent::getEventType)
                .containsExactly("BOOKING_CONFIRMED");
        assertThat(outboxRepository.findByAggregateIdOrderByIdAsc(loserId))
                .extracting(OutboxEvent::getEventType)
                .containsExactly("BOOKING_REFUNDED");
    }

    private void awaitInitiatedPayment(long bookingId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (paymentRepository.findFirstByBookingIdAndStatusOrderByIdDesc(bookingId, PaymentStatus.INITIATED).isPresent()) {
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("Timed out waiting for INITIATED payment row on booking " + bookingId);
    }

    private List<User> createUsers(int count) {
        Instant now = Instant.now(clock);
        String dummyHash = passwordEncoder.encode("TestPass@123");
        List<User> batch = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            batch.add(new User("User " + i, "user" + i + "-" + UUID.randomUUID() + "@example.com", dummyHash, Role.USER, now));
        }
        return userRepository.saveAllAndFlush(batch);
    }

    private List<String> createUsersAndTokens(int count) {
        return createUsers(count).stream().map(jwtService::generateToken).toList();
    }

    private List<HttpResponse<String>> runConcurrently(int count, IntTask task) throws Exception {
        CountDownLatch startGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(count)) {
            List<Callable<HttpResponse<String>>> tasks = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                final int idx = i;
                tasks.add(() -> {
                    startGate.await();
                    return task.run(idx);
                });
            }
            List<Future<HttpResponse<String>>> futures = new ArrayList<>(count);
            for (Callable<HttpResponse<String>> c : tasks) {
                futures.add(pool.submit(c));
            }
            startGate.countDown();

            List<HttpResponse<String>> results = new ArrayList<>(count);
            for (Future<HttpResponse<String>> f : futures) {
                results.add(f.get());
            }
            return results;
        }
    }

    @FunctionalInterface
    private interface IntTask {
        HttpResponse<String> run(int index) throws Exception;
    }

    private HttpResponse<String> postHold(String token, String idempotencyKey, long showId, List<Long> seatIds) throws Exception {
        String body = objectMapper.writeValueAsString(new HoldPayload(showId, seatIds));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/bookings/hold"))
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postPay(String token, String idempotencyKey, long bookingId,
                                         String provider, String testScenario) throws Exception {
        String body = objectMapper.writeValueAsString(new PayPayload(provider, testScenario));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/bookings/" + bookingId + "/pay"))
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postEmpty(String token, String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode readJson(String body) {
        return objectMapper.readTree(body);
    }

    private record HoldPayload(long showId, List<Long> showSeatIds) {
    }

    private record PayPayload(String provider, String testScenario) {
    }
}

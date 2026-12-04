package com.ticketbooking.payment;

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
import com.ticketbooking.payment.gateway.GatewayStatus;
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
class PaymentAndCancellationIntegrationTest {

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
    private User testUser;
    private String userToken;
    private long showId;
    private List<ShowSeat> showSeats;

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

        Instant now = Instant.now(clock);
        testUser = userRepository.saveAndFlush(new User(
                "Rahul Sharma", "rahul@example.com", passwordEncoder.encode("User@1234"), Role.USER, now));
        userToken = jwtService.generateToken(testUser);

        var city = adminCatalogService.createCity(new CreateCityRequest("Bengaluru", "Karnataka"));
        var theatre = adminCatalogService.createTheatre(new CreateTheatreRequest(city.id(), "INOX", "Indiranagar"));
        var screen = adminCatalogService.createScreen(new CreateScreenRequest(
                theatre.id(), "Audi 1", List.of(new SeatRowSpec("A", 5, SeatType.REGULAR))));
        var movie = adminCatalogService.createMovie(new CreateMovieRequest(
                "Dune: Part Two", "English", "Sci-Fi", 166, LocalDate.of(2025, 1, 1)));

        Instant start = now.plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        showId = adminCatalogService.createShow(new CreateShowRequest(
                movie.id(), screen.id(), start,
                new BigDecimal("250.00"), new BigDecimal("400.00"), new BigDecimal("650.00"))).id();
        showSeats = showSeatRepository.findAllByShowIdWithSeatOrdered(showId);
    }

    @Test
    void test5_paymentDeclineAndRetryOnSameHoldPlusHistory() throws Exception {
        long s0 = showSeats.get(0).getId();
        long s1 = showSeats.get(1).getId();
        long bookingId = holdSeats(List.of(s0, s1));

        // Attempt 1: DECLINE -> 402, booking stays PENDING_PAYMENT, locks stay intact
        HttpResponse<String> declineRes = postPay("pay-decline-1", bookingId, "MOCK_CARD", "DECLINE");
        assertThat(declineRes.statusCode()).isEqualTo(402);
        assertThat(readJson(declineRes.body()).path("errorCode").asText()).isEqualTo("PAYMENT_DECLINED");
        assertThat(bookingRepository.findById(bookingId).orElseThrow().getStatus()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        assertThat(redisTemplate.hasKey(CatalogCacheKeys.seatLockKey(showId, s0))).isTrue();
        assertThat(redisTemplate.hasKey(RedisSeatLockService.userHoldKey(testUser.getId(), showId))).isTrue();

        // Attempt 2: Retry with new Idempotency-Key and SUCCESS -> 200 CONFIRMED
        HttpResponse<String> successRes = postPay("pay-success-2", bookingId, "MOCK_UPI", "SUCCESS");
        assertThat(successRes.statusCode()).isEqualTo(200);
        JsonNode confirmedJson = readJson(successRes.body());
        assertThat(confirmedJson.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(confirmedJson.path("totalAmount").decimalValue()).isEqualByComparingTo("500.00");

        List<Payment> payments = paymentRepository.findByBookingIdOrderByCreatedAtAscIdAsc(bookingId);
        assertThat(payments).extracting(Payment::getStatus)
                .containsExactly(PaymentStatus.FAILED, PaymentStatus.SUCCESS);

        assertThat(redisTemplate.hasKey(CatalogCacheKeys.seatLockKey(showId, s0))).isFalse();
        assertThat(redisTemplate.hasKey(RedisSeatLockService.userHoldKey(testUser.getId(), showId))).isFalse();

        List<OutboxEvent> outbox = outboxRepository.findByAggregateIdOrderByIdAsc(bookingId);
        assertThat(outbox).extracting(OutboxEvent::getEventType).containsExactly("BOOKING_CONFIRMED");

        // /my and /{bookingId} endpoints reflect seats & both payments
        HttpResponse<String> myRes = get("/api/v1/bookings/my");
        assertThat(myRes.statusCode()).isEqualTo(200);
        assertThat(readJson(myRes.body()).size()).isEqualTo(1);

        HttpResponse<String> detailRes = get("/api/v1/bookings/" + bookingId);
        assertThat(detailRes.statusCode()).isEqualTo(200);
        assertThat(readJson(detailRes.body()).path("payments").size()).isEqualTo(2);
    }

    @Test
    void test9_concurrentDoubleCancellationFreesSeatsAndRefundsOnce() throws Exception {
        long s0 = showSeats.get(0).getId();
        long s1 = showSeats.get(1).getId();
        long bookingId = holdSeats(List.of(s0, s1));
        assertThat(postPay("pay-for-cancel", bookingId, "MOCK_UPI", "SUCCESS").statusCode()).isEqualTo(200);

        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return postEmpty("/api/v1/bookings/" + bookingId + "/cancel");
                }));
            }
            gate.countDown();

            for (Future<HttpResponse<String>> f : futures) {
                HttpResponse<String> res = f.get();
                assertThat(res.statusCode()).isEqualTo(200);
                assertThat(readJson(res.body()).path("status").asText()).isEqualTo("CANCELLED");
            }
        }

        Booking cancelled = bookingRepository.findById(bookingId).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(BookingStatus.CANCELLED);

        List<ShowSeat> afterSeats = showSeatRepository.findAllByShowIdWithSeatOrdered(showId);
        assertThat(afterSeats.get(0).getStatus()).isEqualTo(ShowSeatStatus.AVAILABLE);
        assertThat(afterSeats.get(0).getBookingId()).isNull();
        assertThat(afterSeats.get(1).getStatus()).isEqualTo(ShowSeatStatus.AVAILABLE);
        assertThat(afterSeats.get(1).getBookingId()).isNull();

        assertThat(mockPaymentGateway.getUniqueRefundCount()).isEqualTo(1);
        List<OutboxEvent> outbox = outboxRepository.findByAggregateIdOrderByIdAsc(bookingId);
        assertThat(outbox).extracting(OutboxEvent::getEventType)
                .containsExactly("BOOKING_CONFIRMED", "BOOKING_CANCELLED");
    }

    @Test
    void test11_concurrentDuplicatePaymentOnConfirmedBookingEmitsNoFailureEvent() throws Exception {
        long s0 = showSeats.get(0).getId();
        long bookingId = holdSeats(List.of(s0));

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            // Payment 1 starts SLOW_SUCCESS (1.2s)
            Future<HttpResponse<String>> slowPayFuture = pool.submit(() ->
                    postPay("dup-pay-slow-1", bookingId, "MOCK_CARD", "SLOW_SUCCESS"));

            // Wait briefly until Payment 1 is in flight, then Payment 2 succeeds immediately
            Thread.sleep(150);
            Future<HttpResponse<String>> fastPayFuture = pool.submit(() ->
                    postPay("dup-pay-fast-2", bookingId, "MOCK_UPI", "SUCCESS"));

            HttpResponse<String> fastRes = fastPayFuture.get();
            HttpResponse<String> slowRes = slowPayFuture.get();

            assertThat(fastRes.statusCode()).isEqualTo(200);
            assertThat(readJson(fastRes.body()).path("status").asText()).isEqualTo("CONFIRMED");

            assertThat(slowRes.statusCode()).isEqualTo(200);
            JsonNode slowJson = readJson(slowRes.body());
            assertThat(slowJson.path("status").asText()).isEqualTo("CONFIRMED");
            assertThat(slowJson.path("duplicatePaymentRefunded").asBoolean()).isTrue();
        }

        assertThat(bookingRepository.findById(bookingId).orElseThrow().getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        List<Payment> payments = paymentRepository.findByBookingIdOrderByCreatedAtAscIdAsc(bookingId);
        assertThat(payments).extracting(Payment::getStatus)
                .containsExactlyInAnyOrder(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED);

        assertThat(mockPaymentGateway.getUniqueRefundCount()).isEqualTo(1);
        List<OutboxEvent> outbox = outboxRepository.findByAggregateIdOrderByIdAsc(bookingId);
        assertThat(outbox).extracting(OutboxEvent::getEventType).containsExactly("BOOKING_CONFIRMED");
    }

    @Test
    void crashAfterChargeLeavesPaymentInitiatedAndReturns502() throws Exception {
        long s0 = showSeats.get(0).getId();
        long bookingId = holdSeats(List.of(s0));
        String crashKey = "pay-crash-key-" + UUID.randomUUID();

        HttpResponse<String> crashRes = postPay(crashKey, bookingId, "MOCK_UPI", "CRASH_AFTER_CHARGE");
        assertThat(crashRes.statusCode()).isEqualTo(502);
        assertThat(readJson(crashRes.body()).path("errorCode").asText()).isEqualTo("PAYMENT_OUTCOME_UNKNOWN");

        Payment payment = paymentRepository.findByIdempotencyKey(crashKey).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.INITIATED);
        assertThat(mockPaymentGateway.getStatus(crashKey).status()).isEqualTo(GatewayStatus.SUCCESS);

        // Replaying the same key while INITIATED returns 409 PAYMENT_IN_PROGRESS
        HttpResponse<String> replayRes = postPay(crashKey, bookingId, "MOCK_UPI", "SUCCESS");
        assertThat(replayRes.statusCode()).isEqualTo(409);
        assertThat(readJson(replayRes.body()).path("errorCode").asText()).isEqualTo("PAYMENT_IN_PROGRESS");
    }

    private long holdSeats(List<Long> seatIds) throws Exception {
        String body = objectMapper.writeValueAsString(new HoldPayload(showId, seatIds));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/bookings/hold"))
                .header("Authorization", "Bearer " + userToken)
                .header("Idempotency-Key", "hold-" + UUID.randomUUID())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(201);
        return readJson(res.body()).path("bookingId").asLong();
    }

    private HttpResponse<String> postPay(String idempotencyKey, long bookingId,
                                         String provider, String testScenario) throws Exception {
        String body = objectMapper.writeValueAsString(new PayPayload(provider, testScenario));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/bookings/" + bookingId + "/pay"))
                .header("Authorization", "Bearer " + userToken)
                .header("Idempotency-Key", idempotencyKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postEmpty(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + userToken)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + userToken)
                .GET()
                .build();
        return httpClient.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode readJson(String body) {
        return objectMapper.readTree(body);
    }

    private record HoldPayload(long showId, List<Long> showSeatIds) {
    }

    private record PayPayload(String provider, String testScenario) {
    }
}

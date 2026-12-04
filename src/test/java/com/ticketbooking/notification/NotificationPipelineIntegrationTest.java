package com.ticketbooking.notification;

import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;
import com.ticketbooking.auth.repository.UserRepository;
import com.ticketbooking.auth.security.JwtService;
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
import com.ticketbooking.catalog.repository.CityRepository;
import com.ticketbooking.catalog.repository.MovieRepository;
import com.ticketbooking.catalog.repository.ScreenRepository;
import com.ticketbooking.catalog.repository.SeatRepository;
import com.ticketbooking.catalog.repository.ShowRepository;
import com.ticketbooking.catalog.repository.ShowSeatRepository;
import com.ticketbooking.catalog.repository.TheatreRepository;
import com.ticketbooking.catalog.service.AdminCatalogService;
import com.ticketbooking.common.config.KafkaConfig;
import com.ticketbooking.common.outbox.OutboxEvent;
import com.ticketbooking.common.outbox.OutboxPoller;
import com.ticketbooking.common.outbox.OutboxRepository;
import com.ticketbooking.common.outbox.OutboxStatus;
import com.ticketbooking.notification.consumer.BookingEventConsumer;
import com.ticketbooking.notification.repository.ProcessedEventRepository;
import com.ticketbooking.payment.gateway.MockPaymentGateway;
import com.ticketbooking.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.kafka.admin.auto-create=true",
                "spring.kafka.listener.auto-startup=true",
                "app.kafka.retry-attempts=3",
                "app.kafka.retry-delay-ms=200"
        }
)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NotificationPipelineIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("ticket_booking")
            .withUsername("ticket_user")
            .withPassword("ticket_pass")
            .withCommand("--default-time-zone=+00:00");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    @Container
    static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.34.1")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/api/v1/messages").forPort(8025).forStatusCode(200));

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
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
    private ProcessedEventRepository processedEventRepository;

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
    private OutboxPoller outboxPoller;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private BookingEventConsumer bookingEventConsumer;

    @Autowired
    private Clock clock;

    private final HttpClient httpClient = HttpClient.newHttpClient();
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
        bookingEventConsumer.resetDltCount();

        processedEventRepository.deleteAllInBatch();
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
        User user = userRepository.saveAndFlush(new User(
                "Rahul Sharma", "rahul@example.com", passwordEncoder.encode("User@1234"), Role.USER, now));
        userToken = jwtService.generateToken(user);

        var city = adminCatalogService.createCity(new CreateCityRequest("Mumbai", "Maharashtra"));
        var theatre = adminCatalogService.createTheatre(new CreateTheatreRequest(city.id(), "PVR", "Andheri"));
        var screen = adminCatalogService.createScreen(new CreateScreenRequest(
                theatre.id(), "Audi 1", List.of(new SeatRowSpec("A", 3, SeatType.REGULAR))));
        var movie = adminCatalogService.createMovie(new CreateMovieRequest(
                "Interstellar", "English", "Sci-Fi", 169, LocalDate.of(2025, 1, 1)));

        Instant start = now.plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        showId = adminCatalogService.createShow(new CreateShowRequest(
                movie.id(), screen.id(), start,
                new BigDecimal("250.00"), new BigDecimal("400.00"), new BigDecimal("650.00"))).id();
        showSeats = showSeatRepository.findAllByShowIdWithSeatOrdered(showId);
    }

    @Test
    @Order(1)
    void test8_outboxPollerKafkaAndIdempotentConsumerDeduplication() throws Exception {
        long s0 = showSeats.get(0).getId();
        long bookingId = holdAndPaySuccess(s0);

        int published = outboxPoller.pollAndPublish();
        assertThat(published).isEqualTo(1);

        List<OutboxEvent> outboxEvents = outboxRepository.findByAggregateIdOrderByIdAsc(bookingId);
        assertThat(outboxEvents).hasSize(1);
        OutboxEvent sentEvent = outboxEvents.get(0);
        assertThat(sentEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(sentEvent.getSentAt()).isNotNull();

        // Wait for Kafka consumer to send 1 email to Mailpit and record processed_events
        JsonNode mailpitInbox = awaitMailpitMessageCount(1);
        assertThat(mailpitInbox.path("total").asInt()).isEqualTo(1);
        assertThat(mailpitInbox.path("messages").get(0).path("Subject").asText()).contains("Ticket Confirmed:");
        assertThat(processedEventRepository.existsById(sentEvent.getEventId())).isTrue();

        // Duplicate delivery of exact same event_id to Kafka must be ignored -> Mailpit still has 1 email
        kafkaTemplate.send(KafkaConfig.BOOKING_EVENTS_TOPIC, String.valueOf(bookingId), sentEvent.getPayload())
                .get(5, TimeUnit.SECONDS);
        kafkaTemplate.send(KafkaConfig.BOOKING_EVENTS_TOPIC, String.valueOf(bookingId), sentEvent.getPayload())
                .get(5, TimeUnit.SECONDS);

        Thread.sleep(1000);
        assertThat(fetchMailpitInbox().path("total").asInt()).isEqualTo(1);
    }

    @Test
    @Order(2)
    void smtpOutageRetriesAndRoutesToDeadLetterTopic() throws Exception {
        // Simulate SMTP outage by stopping Mailpit before publishing a new event
        MAILPIT.stop();

        String dltEventId = UUID.randomUUID().toString();
        String payload = """
                {
                  "eventId": "%s",
                  "eventType": "BOOKING_CONFIRMED",
                  "bookingId": 9999,
                  "bookingCode": "BK-DLT9999",
                  "userId": 1,
                  "userEmail": "rahul@example.com",
                  "showId": %d,
                  "totalAmount": 250.00,
                  "gatewayRef": "MOCK-TXN-DLT",
                  "seatCount": 1
                }
                """.formatted(dltEventId, showId);

        kafkaTemplate.send(KafkaConfig.BOOKING_EVENTS_TOPIC, "9999", payload).get(5, TimeUnit.SECONDS);

        awaitDltCount(1);
        assertThat(bookingEventConsumer.getDltCount()).isGreaterThanOrEqualTo(1);
        assertThat(processedEventRepository.existsById(dltEventId)).isFalse();
    }

    private long holdAndPaySuccess(long seatId) throws Exception {
        String holdBody = objectMapper.writeValueAsString(new HoldPayload(showId, List.of(seatId)));
        HttpRequest holdReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/bookings/hold"))
                .header("Authorization", "Bearer " + userToken)
                .header("Idempotency-Key", "hold-" + UUID.randomUUID())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(holdBody))
                .build();
        HttpResponse<String> holdRes = httpClient.send(holdReq, HttpResponse.BodyHandlers.ofString());
        assertThat(holdRes.statusCode()).isEqualTo(201);
        long bookingId = objectMapper.readTree(holdRes.body()).path("bookingId").asLong();

        HttpRequest payReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/bookings/" + bookingId + "/pay"))
                .header("Authorization", "Bearer " + userToken)
                .header("Idempotency-Key", "pay-" + UUID.randomUUID())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"provider": "MOCK_UPI", "testScenario": "SUCCESS"}
                        """))
                .build();
        HttpResponse<String> payRes = httpClient.send(payReq, HttpResponse.BodyHandlers.ofString());
        assertThat(payRes.statusCode()).isEqualTo(200);
        return bookingId;
    }

    private JsonNode awaitMailpitMessageCount(int expectedCount) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode inbox = fetchMailpitInbox();
            if (inbox.path("total").asInt() >= expectedCount) {
                return inbox;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("Timed out waiting for Mailpit message count=" + expectedCount);
    }

    private JsonNode fetchMailpitInbox() throws Exception {
        String url = "http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1/messages";
        HttpRequest req = HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(200);
        return objectMapper.readTree(res.body());
    }

    private void awaitDltCount(int minCount) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < deadline) {
            if (bookingEventConsumer.getDltCount() >= minCount) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Timed out waiting for DLT count >= " + minCount
                + " (actual=" + bookingEventConsumer.getDltCount() + ")");
    }

    private record HoldPayload(long showId, List<Long> showSeatIds) {
    }
}

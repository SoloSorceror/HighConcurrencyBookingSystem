package com.ticketbooking;

import com.ticketbooking.common.config.BookingProperties;
import com.ticketbooking.common.util.BookingCodeGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FoundationIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("ticket_booking")
            .withUsername("ticket_user")
            .withPassword("ticket_pass")
            .withCommand("--default-time-zone=+00:00");

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl()
                + "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Environment environment;

    @Autowired
    private Clock clock;

    @Autowired
    private BookingProperties bookingProperties;

    @Autowired
    private BookingCodeGenerator bookingCodeGenerator;

    @Test
    void flywayCreatesAll13TablesAndExcludesDevSeedInTestProfile() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'",
                String.class
        );

        assertThat(tables).contains(
                "cities", "theatres", "screens", "seats", "movies", "shows",
                "users", "bookings", "show_seats", "booking_seats", "payments",
                "outbox_events", "processed_events"
        );

        Integer cityCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cities", Integer.class);
        assertThat(cityCount).isZero();
    }

    @Test
    void guardrailsUtcClockAndBookingPropertiesAreConfigured() {
        assertThat(environment.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);

        String sessionTz = jdbcTemplate.queryForObject("SELECT @@session.time_zone", String.class);
        assertThat(sessionTz).isEqualTo("+00:00");

        assertThat(bookingProperties.maxSeatsPerHold()).isEqualTo(10);
        assertThat(bookingProperties.holdTtlSeconds()).isEqualTo(420L);
        assertThat(bookingProperties.uiCountdownSeconds()).isEqualTo(300L);
        assertThat(bookingProperties.cancellationCutoffMinutes()).isEqualTo(30L);
    }

    @Test
    void swaggerUiLoadsAndProtectedRoutesRequireAuthentication() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("High-Concurrency Ticket Booking Engine API")));

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/bookings/my"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/admin/cities"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bookingCodeGeneratorProducesUniqueFormattedCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String code = bookingCodeGenerator.generate();
            assertThat(code).matches("^BK-[A-HJ-NP-Z2-9]{8}$");
            codes.add(code);
        }
        assertThat(codes).hasSize(1000);
    }
}

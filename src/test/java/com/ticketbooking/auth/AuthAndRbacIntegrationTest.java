package com.ticketbooking.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;
import com.ticketbooking.auth.repository.UserRepository;
import com.ticketbooking.auth.security.AuthenticatedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndRbacIntegrationTest {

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

    @TestConfiguration
    static class ProbeConfig {

        @RestController
        static class RbacProbeController {

            @GetMapping("/api/v1/cities/rbac-probe")
            public Map<String, String> publicEndpoint() {
                return Map.of("access", "public");
            }

            @GetMapping("/api/v1/bookings/rbac-probe")
            public Map<String, Object> userEndpoint(@AuthenticationPrincipal AuthenticatedUser user) {
                return Map.of("userId", user.getUserId(), "role", user.getRole().name());
            }

            @PostMapping("/api/v1/admin/rbac-probe")
            public Map<String, Object> adminEndpoint(@AuthenticationPrincipal AuthenticatedUser user) {
                return Map.of("userId", user.getUserId(), "role", user.getRole().name());
            }
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private Clock clock;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void cleanUsers() {
        userRepository.deleteAll();
    }

    @Test
    void signupPersistsHashedPasswordAndRejectsDuplicatesAndInvalidPayloads() throws Exception {
        String signupPayload = """
                {
                  "name": "Priya Nair",
                  "email": "Priya.Nair@Example.com",
                  "password": "StrongPassword1!"
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("priya.nair@example.com"))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        long userId = body.path("user").path("id").asLong();
        User saved = userRepository.findById(userId).orElseThrow();
        assertThat(saved.getPasswordHash()).isNotEqualTo("StrongPassword1!");
        assertThat(passwordEncoder.matches("StrongPassword1!", saved.getPasswordHash())).isTrue();

        // Duplicate email (different casing) returns 409 EMAIL_ALREADY_EXISTS
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupPayload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("EMAIL_ALREADY_EXISTS"));

        // Invalid input returns 400 VALIDATION_ERROR with fieldErrors
        String invalidPayload = """
                {
                  "name": "",
                  "email": "not-an-email",
                  "password": "short"
                }
                """;
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

    @Test
    void loginAndStatelessJwtRbacWorkForUserAndAdmin() throws Exception {
        // Signup a regular USER
        String userSignup = """
                {
                  "name": "Arjun Mehta",
                  "email": "arjun@example.com",
                  "password": "UserPass@123"
                }
                """;
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userSignup))
                .andExpect(status().isCreated());

        // Wrong password -> 401
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "arjun@example.com", "password": "WrongPassword"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"));

        // Unknown email -> 401
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "nobody@example.com", "password": "UserPass@123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"));

        // Valid USER login -> 200
        MvcResult userLoginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "ARJUN@example.com", "password": "UserPass@123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode userLoginJson = objectMapper.readTree(userLoginRes.getResponse().getContentAsString());
        String userToken = userLoginJson.path("accessToken").asText();
        long userId = userLoginJson.path("user").path("id").asLong();

        // Public catalog route without token -> 200
        mockMvc.perform(get("/api/v1/cities/rbac-probe"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access").value("public"));

        // Protected routes without token or with malformed token -> 401
        mockMvc.perform(get("/api/v1/bookings/rbac-probe"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/bookings/rbac-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());

        // USER token on /bookings/** -> 200 with exact userId; on /admin/** -> 403
        mockMvc.perform(get("/api/v1/bookings/rbac-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/api/v1/admin/rbac-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // Seed ADMIN user and log in
        User admin = userRepository.saveAndFlush(new User(
                "Admin User",
                "admin@ticketbooking.com",
                passwordEncoder.encode("AdminPass@123"),
                Role.ADMIN,
                Instant.now(clock)
        ));

        MvcResult adminLoginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "admin@ticketbooking.com", "password": "AdminPass@123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andReturn();
        String adminToken = objectMapper.readTree(adminLoginRes.getResponse().getContentAsString())
                .path("accessToken").asText();

        // ADMIN token on /admin/** -> 200; on /bookings/** -> 403
        mockMvc.perform(post("/api/v1/admin/rbac-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(admin.getId()))
                .andExpect(jsonPath("$.role").value("ADMIN"));

        mockMvc.perform(get("/api/v1/bookings/rbac-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isForbidden());
    }
}

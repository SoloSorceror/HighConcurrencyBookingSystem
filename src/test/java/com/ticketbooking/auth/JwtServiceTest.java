package com.ticketbooking.auth;

import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;
import com.ticketbooking.auth.security.JwtProperties;
import com.ticketbooking.auth.security.JwtService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String TEST_SECRET =
            "dGlja2V0LWJvb2tpbmctZW5naW5lLWRldi1zZWNyZXQta2V5LW11c3QtYmUtYXQtbGVhc3QtMjU2LWJpdHMtbG9uZw==";

    @Test
    void generateAndParseRoundTripsClaims() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(TEST_SECRET, 3600), clock);

        User user = new User("Rahul", "rahul@example.com", "hash", Role.USER, Instant.now(clock));
        user.setId(42L);

        String token = jwtService.generateToken(user);
        JwtService.JwtClaims claims = jwtService.parseToken(token);

        assertThat(claims.userId()).isEqualTo(42L);
        assertThat(claims.email()).isEqualTo("rahul@example.com");
        assertThat(claims.role()).isEqualTo(Role.USER);
    }

    @Test
    void tamperedTokenIsRejected() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);
        JwtService jwtService = new JwtService(new JwtProperties(TEST_SECRET, 3600), clock);

        User user = new User("Rahul", "rahul@example.com", "hash", Role.USER, Instant.now(clock));
        user.setId(42L);

        String token = jwtService.generateToken(user);
        String tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThatThrownBy(() -> jwtService.parseToken(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        Instant issuedAt = Instant.parse("2026-12-04T12:00:00Z");
        JwtProperties props = new JwtProperties(TEST_SECRET, 60);
        JwtService issuer = new JwtService(props, Clock.fixed(issuedAt, ZoneOffset.UTC));
        JwtService verifierLater = new JwtService(props, Clock.fixed(issuedAt.plusSeconds(120), ZoneOffset.UTC));

        User user = new User("Admin", "admin@ticketbooking.com", "hash", Role.ADMIN, issuedAt);
        user.setId(1L);

        String token = issuer.generateToken(user);

        assertThatThrownBy(() -> verifierLater.parseToken(token))
                .isInstanceOf(ExpiredJwtException.class);
    }
}

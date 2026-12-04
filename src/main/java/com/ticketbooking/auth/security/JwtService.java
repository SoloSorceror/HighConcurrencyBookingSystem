package com.ticketbooking.auth.security;

import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    public record JwtClaims(Long userId, String email, Role role) {
    }

    private final JwtProperties jwtProperties;
    private final Clock clock;
    private final SecretKey signingKey;

    public JwtService(JwtProperties jwtProperties, Clock clock) {
        this.jwtProperties = jwtProperties;
        this.clock = clock;
        this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.secret()));
    }

    public String generateToken(User user) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plusSeconds(jwtProperties.expirationSeconds());
        return Jwts.builder()
                .subject(user.getEmail())
                .claim("uid", user.getId())
                .claim("role", user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
    }

    public JwtClaims parseToken(String token) {
        JwtParser parser = Jwts.parser()
                .verifyWith(signingKey)
                .clock(() -> Date.from(Instant.now(clock)))
                .build();

        Claims claims = parser.parseSignedClaims(token).getPayload();
        Number uid = claims.get("uid", Number.class);
        String roleName = claims.get("role", String.class);
        if (uid == null || roleName == null || claims.getSubject() == null) {
            throw new IllegalArgumentException("JWT missing required claims");
        }
        return new JwtClaims(uid.longValue(), claims.getSubject(), Role.valueOf(roleName));
    }

    public long getExpirationSeconds() {
        return jwtProperties.expirationSeconds();
    }
}

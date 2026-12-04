package com.ticketbooking.common.util;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates collision-resistant human-readable booking reference codes (e.g., BK-9F4A2C7E).
 */
@Component
public class BookingCodeGenerator {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    public String generate() {
        StringBuilder sb = new StringBuilder(3 + CODE_LENGTH);
        sb.append("BK-");
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}

package com.ticketbooking.common.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
        Instant timestamp,
        int status,
        String errorCode,
        String message,
        String path,
        Map<String, String> fieldErrors
) {
    public ErrorResponse(Instant timestamp, int status, String errorCode, String message, String path) {
        this(timestamp, status, errorCode, message, path, null);
    }
}

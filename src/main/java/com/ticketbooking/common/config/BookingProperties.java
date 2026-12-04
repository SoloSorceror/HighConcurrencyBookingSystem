package com.ticketbooking.common.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.booking")
public record BookingProperties(
        @Min(1) int maxSeatsPerHold,
        @Min(1) long holdTtlSeconds,
        @Min(1) long uiCountdownSeconds,
        @Min(0) long cancellationCutoffMinutes
) {
}

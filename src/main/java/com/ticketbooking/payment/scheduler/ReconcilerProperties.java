package com.ticketbooking.payment.scheduler;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.reconciler")
public record ReconcilerProperties(
        @Min(0) long gracePeriodSeconds,
        @Min(0) long cancelGracePeriodSeconds
) {
}

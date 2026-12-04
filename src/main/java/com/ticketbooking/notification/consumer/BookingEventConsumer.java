package com.ticketbooking.notification.consumer;

import com.ticketbooking.common.config.KafkaConfig;
import com.ticketbooking.notification.dto.BookingEventPayload;
import com.ticketbooking.notification.entity.ProcessedEvent;
import com.ticketbooking.notification.repository.ProcessedEventRepository;
import com.ticketbooking.notification.service.EmailNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
@RequiredArgsConstructor
public class BookingEventConsumer {

    private final ProcessedEventRepository processedEventRepository;
    private final EmailNotificationService emailNotificationService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private final AtomicInteger dltCount = new AtomicInteger();

    // Intentionally non-transactional: SMTP send runs outside any DB transaction, before marking processed_events.
    @RetryableTopic(
            attempts = "${app.kafka.retry-attempts:4}",
            backOff = @BackOff(delayString = "${app.kafka.retry-delay-ms:2000}", multiplier = 2.0),
            dltTopicSuffix = "-dlt",
            autoCreateTopics = "true"
    )
    @KafkaListener(topics = KafkaConfig.BOOKING_EVENTS_TOPIC, groupId = "notification-group")
    public void handleBookingEvent(String rawPayload) {
        BookingEventPayload event = objectMapper.readValue(rawPayload, BookingEventPayload.class);
        if (event.eventId() == null || event.eventId().isBlank()) {
            log.warn("Ignoring booking event without eventId: {}", rawPayload);
            return;
        }

        if (processedEventRepository.existsById(event.eventId())) {
            log.debug("Skipping already processed eventId={}", event.eventId());
            return;
        }

        emailNotificationService.sendBookingEmail(event);

        try {
            processedEventRepository.saveAndFlush(new ProcessedEvent(event.eventId(), Instant.now(clock)));
        } catch (DataIntegrityViolationException ex) {
            log.debug("Concurrent duplicate processed_events insert ignored for eventId={}", event.eventId());
        }
    }

    @DltHandler
    public void handleDlt(String rawPayload,
                          @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
                          @Header(value = KafkaHeaders.EXCEPTION_MESSAGE, required = false) String errorMessage) {
        int count = dltCount.incrementAndGet();
        log.error("Booking event routed to DLT topic={} (count={}) error={} payload={}",
                topic, count, errorMessage, rawPayload);
    }

    public int getDltCount() {
        return dltCount.get();
    }

    public void resetDltCount() {
        dltCount.set(0);
    }
}

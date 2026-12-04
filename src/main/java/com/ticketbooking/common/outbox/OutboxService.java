package com.ticketbooking.common.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent recordBookingEvent(Long bookingId, String eventType, Map<String, Object> payloadData) {
        Instant now = Instant.now(clock);
        String eventId = UUID.randomUUID().toString();

        Map<String, Object> fullPayload = new LinkedHashMap<>(payloadData);
        fullPayload.put("eventId", eventId);
        fullPayload.put("eventType", eventType);
        fullPayload.put("bookingId", bookingId);
        fullPayload.put("occurredAt", now.toString());

        String json = objectMapper.writeValueAsString(fullPayload);
        OutboxEvent event = new OutboxEvent(
                eventId,
                "BOOKING",
                bookingId,
                eventType,
                json,
                OutboxStatus.PENDING,
                0,
                now
        );
        return outboxRepository.save(event);
    }

    @Transactional
    public void markSentTx(Long outboxId, Instant sentAt) {
        outboxRepository.findById(outboxId).ifPresent(event -> {
            if (event.getStatus() == OutboxStatus.PENDING) {
                event.setStatus(OutboxStatus.SENT);
                event.setSentAt(sentAt);
            }
        });
    }

    @Transactional
    public void recordPublishFailureTx(Long outboxId, int maxRetries) {
        outboxRepository.findById(outboxId).ifPresent(event -> {
            if (event.getStatus() == OutboxStatus.PENDING) {
                int nextRetry = event.getRetryCount() + 1;
                event.setRetryCount(nextRetry);
                if (nextRetry >= maxRetries) {
                    event.setStatus(OutboxStatus.FAILED);
                }
            }
        });
    }
}

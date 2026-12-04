package com.ticketbooking.common.outbox;

import com.ticketbooking.common.config.KafkaConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPoller {

    private static final int MAX_RETRIES = 10;
    private static final long SEND_TIMEOUT_SECONDS = 5L;

    private final OutboxRepository outboxRepository;
    private final OutboxService outboxService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Clock clock;

    // Intentionally non-transactional: synchronous Kafka ACKs run outside DB transactions.
    @Scheduled(fixedDelayString = "${app.scheduling.outbox-poller-delay-ms:2000}")
    public int pollAndPublish() {
        List<OutboxEvent> batch = outboxRepository.findTop50ByStatusOrderByCreatedAtAscIdAsc(OutboxStatus.PENDING);
        int publishedCount = 0;

        for (OutboxEvent event : batch) {
            try {
                kafkaTemplate.send(
                        KafkaConfig.BOOKING_EVENTS_TOPIC,
                        String.valueOf(event.getAggregateId()),
                        event.getPayload()
                ).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

                outboxService.markSentTx(event.getId(), Instant.now(clock));
                publishedCount++;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                outboxService.recordPublishFailureTx(event.getId(), MAX_RETRIES);
                log.error("Interrupted while publishing outbox eventId={}; halting batch to preserve ordering",
                        event.getEventId(), ex);
                break;
            } catch (Exception ex) {
                outboxService.recordPublishFailureTx(event.getId(), MAX_RETRIES);
                log.error("Failed to publish outbox eventId={} (aggregateId={}); halting batch to preserve ordering",
                        event.getEventId(), event.getAggregateId(), ex);
                break;
            }
        }
        return publishedCount;
    }
}

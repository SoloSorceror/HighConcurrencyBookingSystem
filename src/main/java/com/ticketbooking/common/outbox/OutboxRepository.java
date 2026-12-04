package com.ticketbooking.common.outbox;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxEvent, Long> {

    List<OutboxEvent> findByAggregateIdOrderByIdAsc(Long aggregateId);

    List<OutboxEvent> findTop50ByStatusOrderByCreatedAtAscIdAsc(OutboxStatus status);
}

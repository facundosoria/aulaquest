package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The columns an administrator needs to triage an outbox event, read
 * without its serialized payload.
 *
 * @param id outbox event identifier
 * @param aggregateId aggregate the event belongs to
 * @param eventType domain event type
 * @param status publication lifecycle status of the event
 * @param attemptCount publication attempts so far
 * @param lastError error of the latest attempt, if any
 * @param createdAt when the event was written
 * @param publishAt earliest publication time of the event, when it was scheduled
 * @param publishingStartedAt when a publisher claimed the event, for a PUBLISHING row
 */
@SuppressWarnings("PMD.CommentSize")
public record OutboxEventSummary(
        UUID id,
        UUID aggregateId,
        String eventType,
        OutboxEventStatus status,
        Integer attemptCount,
        String lastError,
        LocalDateTime createdAt,
        LocalDateTime publishAt,
        LocalDateTime publishingStartedAt) {
}

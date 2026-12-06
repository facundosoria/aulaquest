package ar.edu.utn.frc.tup.p4.outbox.service;

import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.FailedEventResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventSummary;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** Reads failed outbox records and translates them to the stable admin response. */
@Service
@RequiredArgsConstructor
public class FailedOutboxEventsQuery {
    /** Persisted outbox records. */
    private final OutboxEventRepository events;
    /** Time source deciding which publishing claims are stale. */
    private final Clock clock;

    /** Returns one page of an organization's failed event summaries, never reading
     * payloads: legacy FAILED rows, pending rows past the retry alert threshold,
     * and publishing claims older than the publisher's stale-claim threshold.
     * @param organizationId the administrator's organization
     * @param pageable requested page and sort
     * @return failed event response page
     */
    public Page<FailedEventResponse> findFailedEvents(UUID organizationId, Pageable pageable) {
        LocalDateTime staleBefore = LocalDateTime.now(clock)
                .minusSeconds(OutboxPublisher.STALE_CLAIM_THRESHOLD_SECONDS);
        return events.findStuckSummaries(
                        organizationId, OutboxPublisher.ALERT_THRESHOLD, staleBefore, pageable)
                .map(this::toResponse);
    }

    private FailedEventResponse toResponse(OutboxEventSummary event) {
        return new FailedEventResponse(
                event.id(),
                event.aggregateId(),
                event.eventType(),
                event.status().name(),
                event.attemptCount(),
                event.lastError(),
                event.createdAt(),
                event.publishAt(),
                event.publishingStartedAt());
    }
}

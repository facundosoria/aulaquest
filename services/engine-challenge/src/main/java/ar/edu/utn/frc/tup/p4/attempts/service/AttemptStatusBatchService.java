package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusBatchResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ClosureEventPublication;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only batch lookup for service consumers. */
@Service
public class AttemptStatusBatchService {
    /** Attempt storage. */
    private final AttemptRepository attempts;
    /** Publication evidence for closure events. */
    private final OutboxEventRepository outbox;
    /** Zone used for persisted local timestamps. */
    private final Clock clock;

    /** Creates a batch status query.
     * @param attemptRepository attempt storage
     * @param outboxRepository closure event storage
     * @param timeSource source of the persistence time zone
     */
    public AttemptStatusBatchService(
            AttemptRepository attemptRepository, OutboxEventRepository outboxRepository, Clock timeSource) {
        attempts = attemptRepository;
        outbox = outboxRepository;
        clock = timeSource;
    }

    /** Returns one result for every requested identifier, including duplicates.
     * @param ids attempt identifiers
     * @param organizationId organization owning the attempts
     * @return batch response
     */
    @Transactional(readOnly = true)
    public AttemptStatusBatchResponse lookup(List<UUID> ids, UUID organizationId) {
        Map<UUID, AttemptEntity> byId = attempts.findByOrganizationIdAndIdInAndDeletedAtIsNull(
                        organizationId, ids).stream()
                .collect(Collectors.toMap(AttemptEntity::getId, Function.identity()));
        List<UUID> visibleIds = List.copyOf(byId.keySet());
        Map<UUID, List<ClosureEventPublication>> events = visibleIds.isEmpty()
                ? Map.of()
                : outbox.findClosurePublications(visibleIds, AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT,
                        List.of(ChallengeEventTypes.CHALLENGE_COMPLETED, ChallengeEventTypes.CHALLENGE_ABORTED))
                        .stream().collect(Collectors.groupingBy(ClosureEventPublication::aggregateId));
        List<AttemptStatusBatchResponse.Entry> entries = ids.stream()
                .map(id -> entry(id, byId.get(id), events.getOrDefault(id, List.of())))
                .toList();
        return new AttemptStatusBatchResponse(entries);
    }

    private AttemptStatusBatchResponse.Entry entry(
            UUID id, AttemptEntity attempt, List<ClosureEventPublication> events) {
        if (attempt == null) {
            return new AttemptStatusBatchResponse.Missing(id, false);
        }
        boolean closed = attempt.getStatus() == AttemptStatus.COMPLETED
                || attempt.getStatus() == AttemptStatus.FAILED;
        String eventType = attempt.getStatus() == AttemptStatus.COMPLETED
                ? ChallengeEventTypes.CHALLENGE_COMPLETED : ChallengeEventTypes.CHALLENGE_ABORTED;
        Boolean published = closed ? publicationStatus(events, eventType) : null;
        return new AttemptStatusBatchResponse.Found(id, true, attempt.getStatus(), closed,
                attempt.getClosureReason(),
                attempt.getCompletedAt() == null ? null : attempt.getCompletedAt().atZone(clock.getZone()).toInstant(),
                published);
    }

    private Boolean publicationStatus(List<ClosureEventPublication> events, String eventType) {
        return events.stream().filter(event -> eventType.equals(event.eventType()))
                .findFirst().map(event -> event.status() == OutboxEventStatus.PUBLISHED).orElse(null);
    }
}

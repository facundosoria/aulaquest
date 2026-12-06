package ar.edu.utn.frc.tup.p4.llm.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Rechecks pending and held events without replacing their frozen evidence. */
@Service
@RequiredArgsConstructor
public class TutorEvaluationDeliveryService {
    /** Spreads retained reviews so a large backlog cannot starve later rows. */
    private static final Duration REVIEW_DELAY = Duration.ofMinutes(1);
    /** Durable events, locked during policy transitions. */
    private final LlmOutboxRepository repository;
    /** Current limits and verified peer readiness. */
    private final TutorEvaluationDeliveryPolicy policy;

    /**
     * Reviews an eligible event and persists its retention decision.
     * @param id stable event identity
     * @return unchanged event only when safe to send
     */
    @Transactional
    public Optional<LlmOutboxEventEntity> prepare(UUID id) {
        return repository.findByIdForUpdate(id).flatMap(event -> {
            Instant now = Instant.now();
            if ((event.getStatus() != LlmOutboxStatus.PENDING && event.getStatus() != LlmOutboxStatus.HELD)
                    || event.getNextAttemptAt() == null || event.getNextAttemptAt().isAfter(now)) {
                return Optional.empty();
            }
            String reason = policy.retentionReason(event.getEventBody());
            if (reason != null) {
                event.retain(reason, now.plus(REVIEW_DELAY));
                repository.save(event);
                return Optional.empty();
            }
            if (event.getStatus() == LlmOutboxStatus.HELD) {
                event.release();
                repository.save(event);
            }
            return Optional.of(event);
        });
    }
}

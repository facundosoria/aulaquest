package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptEventPayloads;
import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.llm.score.ChallengeEngineScoreForwarder;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreProcessor;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreUpdate;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;

/** Stores transport intent atomically with the accepted result or correction. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MotorDeliveryStore implements ChallengeEngineScoreForwarder {
    /** Durable notification repository. */
    private final MotorDeliveryRepository repository;
    /** Explicit Motor integration configuration. */
    private final MotorAiProperties properties;
    /** Configured JSON serializer. */
    private final ObjectMapper mapper;
    /** Request correlation captured with each notification. */
    private final KafkaCorrelationContext correlation;
    /** Attempt lock and identity lookup. */
    private final AttemptJpaRepository attempts;
    /** Platform topic and producer identity. */
    private final PlatformEventBusProperties bus;

    /** Stores announcement intent with the freeze transaction.
     * @param attempt frozen attempt
     */
    @Transactional
    public void announce(AttemptEntity attempt) {
        if (!properties.isEnabled() || !attempt.isLlmAllowed()) {
            return;
        }
        requireOrganization(attempt);
        UUID id = UUID.randomUUID();
        MotorAiRequest request = new MotorAiRequest(id, "SCORE_DEFERRED",
                UUID.fromString(attempt.getCourseCohortId()), UUID.fromString(attempt.getStudentId()),
                null, null, attempt.getSubmissionDatetime(), null, null, null);
        save(id, attempt.getId(), attempt.getOrganizationId(), "ANNOUNCEMENT", "ANNOUNCEMENT", request);
    }

    /** Preserves the original T07 identity and projects only agreed fields. */
    @Override
    @Transactional
    public void forward(LlmScoreUpdate update) {
        if (!properties.isEnabled()) {
            return;
        }
        AttemptEntity attempt = attempts.findByIdForUpdate(update.attemptId().toString())
                .orElseThrow(() -> new IllegalStateException("Cannot store a Motor result for a missing attempt"));
        announce(attempt);
        if (LlmScoreProcessor.SCORE_UNDER_REVIEW.equals(update.eventType())) {
            // A held result is non-terminal. The existing announcement does not extend Motor's deadline.
            // Only the final SCORE_CALCULATED is forwarded as a result.
            return;
        }
        try {
            save(update.eventId(), update.attemptId().toString(), attempt.getOrganizationId(),
                    update.eventId().toString(), "RESULT",
                    MotorAiRequest.result(update, mapper.readTree(update.detailJson())),
                    update.correlation() == null ? correlation.current() : update.correlation());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot project validated AI result", failure);
        }
    }

    /** Preserves the old publication path when rollout is disabled.
     * @param payload frozen correction
     * @return whether this outbox owns publication
     */
    @Transactional
    public boolean correction(ChallengeCorrectedPayload payload) {
        if (!properties.isEnabled()) {
            return false;
        }
        AttemptEntity attempt = attempts.findByIdForUpdate(payload.attemptId())
                .orElseThrow(() -> new IllegalStateException("Cannot store a Motor correction for a missing attempt"));
        announce(attempt);
        UUID id = UUID.randomUUID();
        save(id, payload.attemptId(), attempt.getOrganizationId(), "CORRECTION", "CORRECTION", new EventEnvelope<>(id,
                bus.getChallengeCorrectedEventType(), 1, Instant.now(), bus.getProducer(),
                AttemptEventPayloads.corrected(payload, attempt),
                attempt.getOrganizationId()));
        return true;
    }

    private void save(UUID id, String attemptId, UUID organizationId, String key, String kind, Object body) {
        save(id, attemptId, organizationId, key, kind, body, correlation.current());
    }

    private void save(UUID id, String attemptId, UUID organizationId, String key, String kind, Object body,
            KafkaCorrelationContext.Correlation context) {
        if (organizationId == null) {
            throw new IllegalStateException("Cannot store a Motor notification without an organization");
        }
        var existing = repository.findByAttemptIdAndIdentityKey(attemptId, key);
        if (existing.isPresent()) {
            if (!organizationId.equals(existing.get().getOrganizationId())) {
                throw new IllegalStateException("Existing Motor notification has a different organization");
            }
            return;
        }
        try {
            Instant now = Instant.now();
            repository.save(MotorDeliveryEntity.builder().id(id).attemptId(attemptId)
                    .organizationId(organizationId).identityKey(key)
                    .kind(kind).body(mapper.writer()
                            .without(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                            .writeValueAsString(body)).traceparent(context.traceparent())
                    .requestId(context.requestId()).status("PENDING").createdAt(now).nextAttemptAt(now).build());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot serialize Motor notification", failure);
        }
    }

    private void requireOrganization(AttemptEntity attempt) {
        if (attempt.getOrganizationId() == null) {
            throw new IllegalStateException("Cannot announce an attempt without an organization");
        }
    }

    /** Confirms durable remote receipt.
     * @param id notification identity
     */
    @Transactional
    public void delivered(UUID id) {
        repository.findByIdForUpdate(id).ifPresent(MotorDeliveryEntity::delivered);
    }

    /** Retains failed notifications without re-evaluating.
     * @param id notification identity
     * @param code safe error code
     * @param blocked whether reconciliation is required
     * @param retryAt next retry time
     */
    @Transactional
    public void failed(UUID id, String code, boolean blocked, Instant retryAt) {
        repository.findByIdForUpdate(id).ifPresent(row -> {
            if (!"DELIVERED".equals(row.getStatus())) {
                row.failed(code, blocked, retryAt);
            }
        });
    }
}

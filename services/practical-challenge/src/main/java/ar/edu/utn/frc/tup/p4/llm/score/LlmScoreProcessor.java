package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmCorrectionJpaRepository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Validates, deduplicates and stores SCORE_* events. */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class LlmScoreProcessor {

    /** Calculated event type. */
    public static final String SCORE_CALCULATED = "SCORE_CALCULATED";
    /** Deferred event type. */
    public static final String SCORE_DEFERRED = "SCORE_DEFERRED";
    /** Evaluation ended without a grade. */
    public static final String SCORE_NOT_EVALUATED = "SCORE_NOT_EVALUATED";
    /** T07 exhausted its configured retry budget. */
    public static final String SCORE_DEFERRED_RETRY_EXHAUSTED = "SCORE_DEFERRED_RETRY_EXHAUSTED";
    /** The evaluator holds a doubtful grade for teacher review; not terminal. */
    public static final String SCORE_UNDER_REVIEW = "SCORE_UNDER_REVIEW";
    /** Reason of a not-evaluated result for a student who never opened the tutor. */
    public static final String NO_CHAT = "NO_CHAT";
    /** Namespace of the deterministic identity of the locally derived NO_CHAT result. */
    private static final String NO_CHAT_IDENTITY = "tema-05:no-chat-terminal:";
    /** Immutable terminal result states. */
    private static final Set<LlmCorrectionStatus> TERMINAL = Set.of(
            LlmCorrectionStatus.DONE, LlmCorrectionStatus.ERROR, LlmCorrectionStatus.NOT_EVALUATED);
    /** Event JSON parser. */
    private final ObjectMapper objectMapper;
    /** Attempt lookup. */
    private final AttemptJpaRepository attemptRepository;
    /** Durable score and idempotency store. */
    private final LlmCorrectionJpaRepository correctionRepository;
    /** Tema 03 forwarding boundary. */
    private final ChallengeEngineScoreForwarder scoreForwarder;
    /** External payload validation. */
    private final LlmScorePayloadValidator payloadValidator;
    /** State projection with terminal precedence. */
    private final LlmEffectiveResultReader effectiveResults;
    /** External envelope and metadata validation. */
    private final LlmScoreEventParser eventParser;

    /**
     * Processes one raw JSON envelope.
     * @param record Kafka record body and required metadata
     * @return true for a recognized score event, false for other event types
     */
    @Transactional
    public boolean process(LlmScoreRecord record) {
        var parsed = eventParser.parse(record);
        if (parsed.isEmpty()) {
            return false;
        }
        var event = parsed.get();
        String eventType = event.type();
        UUID eventId = event.eventId();
        if (correctionRepository.existsByLlmCallId(eventId.toString())) {
            return true;
        }
        Instant timestamp = event.timestamp();
        JsonNode payload = event.payload();
        UUID attemptId = event.attemptId();
        UUID courseCohortId = event.courseCohortId();
        UUID learnerId = event.learnerId();
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId.toString())
                .orElseThrow(() -> new InvalidLlmEventException("attempt_id is unknown"));
        if (correctionRepository.existsByLlmCallId(eventId.toString())) {
            return true;
        }
        validateAttemptContext(attempt, courseCohortId, learnerId, event.organizationId());
        Integer score = payloadValidator.validate(eventType, payload);
        if (!attempt.isLlmAllowed()) {
            // Denied AI use: acknowledge without correction or forwarding.
            return true;
        }
        store(attempt, new LlmScoreUpdate(eventId, eventType, attemptId, courseCohortId, learnerId, score,
                json(payload), timestamp,
                new KafkaCorrelationContext.Correlation(record.traceparent(), record.requestId())), payload);
        return true;
    }

    /**
     * Records the terminal SCORE_NOT_EVALUATED result of an attempt whose student never opened the tutor.
     * The result takes the same path as one received from T07: it is stored under the attempt lock with
     * terminal precedence, so a later conflicting T07 result is audited without replacing it, and it is
     * forwarded to Motor only when it is the effective result. Its identity is deterministic, so a retry
     * or a recovery pass stores it once.
     * @param attemptId attempt aggregate
     * @param correlation request and trace context to propagate
     * @return true when this call stored the result, false when it does not apply or already exists
     */
    @Transactional
    public boolean applyNoChat(UUID attemptId, KafkaCorrelationContext.Correlation correlation) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId.toString())
                .orElseThrow(() -> new InvalidLlmEventException("attempt_id is unknown"));
        UUID eventId = noChatEventId(attemptId);
        if (!attempt.isLlmAllowed() || correctionRepository.existsByLlmCallId(eventId.toString())) {
            return false;
        }
        ObjectNode payload = objectMapper.createObjectNode().put("reason", NO_CHAT);
        payloadValidator.validate(SCORE_NOT_EVALUATED, payload);
        Instant occurredAt = attempt.getSubmissionDatetime() == null
                ? Instant.now() : attempt.getSubmissionDatetime();
        store(attempt, new LlmScoreUpdate(eventId, SCORE_NOT_EVALUATED, attemptId,
                UUID.fromString(attempt.getCourseCohortId()), UUID.fromString(attempt.getStudentId()), null,
                json(payload), occurredAt, correlation), payload);
        return true;
    }

    /**
     * Stable identity of the NO_CHAT result of an attempt.
     * @param attemptId attempt aggregate
     * @return deterministic event identity
     */
    static UUID noChatEventId(UUID attemptId) {
        return UUID.nameUUIDFromBytes((NO_CHAT_IDENTITY + attemptId).getBytes(StandardCharsets.UTF_8));
    }

    private void store(AttemptEntity attempt, LlmScoreUpdate update, JsonNode payload) {
        LlmCorrectionStatus status = status(update.eventType());
        LlmResultDisposition disposition = effectiveResults.find(update.attemptId().toString())
                .map(previous -> disposition(previous, status, payload, update.occurredAt()))
                .orElse(LlmResultDisposition.APPLIED);
        correctionRepository.save(LlmCorrectionEntity.builder()
                .attempt(attempt)
                .llmCallId(update.eventId().toString())
                .score(update.score() == null ? null : update.score().doubleValue())
                .status(status)
                .disposition(disposition)
                .message(update.detailJson())
                .creationDatetime(update.occurredAt())
                .responseDatetime(update.occurredAt())
                .build());
        if (disposition == LlmResultDisposition.CONFLICT) {
            log.warn("Conflicting terminal LLM result {} of type {} for attempt {}; reconciliation required",
                    update.eventId(), update.eventType(), update.attemptId());
        } else if (disposition == LlmResultDisposition.APPLIED) {
            scoreForwarder.forward(update);
        }
    }

    private LlmCorrectionStatus status(String eventType) {
        return switch (eventType) {
            case SCORE_CALCULATED -> LlmCorrectionStatus.DONE;
            case SCORE_NOT_EVALUATED -> LlmCorrectionStatus.NOT_EVALUATED;
            case SCORE_DEFERRED_RETRY_EXHAUSTED -> LlmCorrectionStatus.ERROR;
            case SCORE_UNDER_REVIEW -> LlmCorrectionStatus.UNDER_REVIEW;
            default -> LlmCorrectionStatus.PENDING;
        };
    }

    private LlmResultDisposition disposition(LlmCorrectionEntity previous, LlmCorrectionStatus incoming,
                                              JsonNode payload, Instant timestamp) {
        if (TERMINAL.contains(previous.getStatus())) {
            if (!TERMINAL.contains(incoming)) {
                return LlmResultDisposition.HISTORICAL;
            }
            if (previous.getStatus() == incoming && equivalent(previous.getMessage(), payload)) {
                return LlmResultDisposition.HISTORICAL;
            }
            return LlmResultDisposition.CONFLICT;
        }
        if (!TERMINAL.contains(incoming) && previous.getResponseDatetime() != null
                && !timestamp.isAfter(previous.getResponseDatetime())) {
            return LlmResultDisposition.HISTORICAL;
        }
        return LlmResultDisposition.APPLIED;
    }

    private boolean equivalent(String previous, JsonNode payload) {
        if (previous == null) {
            return false;
        }
        try {
            return payload.equals(objectMapper.readTree(previous));
        } catch (JsonProcessingException malformedHistory) {
            return false;
        }
    }

    private void validateAttemptContext(AttemptEntity attempt, UUID courseCohortId, UUID learnerId,
                                        UUID organizationId) {
        if (!matches(attempt.getCourseCohortId(), courseCohortId)) {
            throw new InvalidLlmEventException("course_cohort_id does not match the attempt");
        }
        if (!matches(attempt.getStudentId(), learnerId)) {
            throw new InvalidLlmEventException("learner_id does not match the attempt");
        }
        if (organizationId != null && !organizationId.equals(attempt.getOrganizationId())) {
            throw new InvalidLlmEventException("organization_id does not match the attempt");
        }
    }

    private boolean matches(String storedValue, UUID eventValue) {
        try {
            return storedValue != null && UUID.fromString(storedValue).equals(eventValue);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private String json(JsonNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not preserve the score payload", failure);
        }
    }
}

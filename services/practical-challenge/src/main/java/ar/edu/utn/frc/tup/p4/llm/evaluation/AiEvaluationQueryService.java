package ar.edu.utn.frc.tup.p4.llm.evaluation;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import ar.edu.utn.frc.tup.p4.llm.score.LlmEffectiveResultReader;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScorePayloadValidator;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreProcessor;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Authorizes the owner or the assigned teacher, then projects the evaluation. */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(AiEvaluationProperties.class)
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public class AiEvaluationQueryService {
    /** Existing attempt read policy and repository boundary. */
    private final CorrectionQueryService attempts;
    /** Accepted result reader, excluding historical and conflicting events. */
    private final LlmEffectiveResultReader evaluations;
    /** Stored external payload parser, never used to serialize entities. */
    private final ObjectMapper objectMapper;
    /** Shared validation of the published evaluator payload. */
    private final LlmScorePayloadValidator payloadValidator;
    /** How long a deferred evaluation may stay pending. */
    private final AiEvaluationProperties properties;
    /** Time source of the pending timeout, so tests can fix it. */
    private final Clock clock;

    /**
     * Reads the published evaluation of an attempt the caller may read: a student's
     * own, or one of a course the professor teaches. Every state that ends without a grade answers with a
     * reason instead of an empty body: an attempt that did not allow the AI, an evaluation that failed and a
     * pending one that outlived the timeout. The read writes nothing, so a late result still replaces them.
     * @param attemptId requested attempt
     * @param callerId authenticated caller
     * @param student whether the caller is limited to their own attempts
     * @return the evaluation, or empty only when the attempt allowed the AI and no accepted result exists
     */
    @Transactional(readOnly = true)
    public Optional<AiEvaluationResponse> find(String attemptId, String callerId, boolean student) {
        var attempt = attempts.authorizedAttempt(attemptId, callerId, student, false);
        Optional<LlmCorrectionEntity> found = evaluations.find(attemptId);
        if (found.isEmpty()) {
            return attempt.isLlmAllowed() ? Optional.empty()
                    : Optional.of(withoutGrade(attempt, AiEvaluationResponse.NOT_EVALUATED,
                            AiEvaluationResponse.REASON_AI_NOT_ALLOWED));
        }
        LlmCorrectionEntity value = found.get();
        AiEvaluationResponse response = switch (value.getStatus()) {
            case DONE -> project(attempt, value);
            case NOT_EVALUATED -> withoutGrade(attempt, AiEvaluationResponse.NOT_EVALUATED, notEvaluatedReason(value));
            case ERROR -> withoutGrade(attempt, AiEvaluationResponse.NOT_EVALUATED,
                    AiEvaluationResponse.REASON_EVALUATION_FAILED);
            // Allow the published review deadline and a grace period for the terminal result.
            case UNDER_REVIEW -> isReviewStale(value)
                    ? withoutGrade(attempt, AiEvaluationResponse.NOT_EVALUATED,
                            AiEvaluationResponse.REASON_EVALUATION_TIMED_OUT)
                    : withoutGrade(attempt, AiEvaluationResponse.UNDER_REVIEW, null);
            case PENDING, IN_PROGRESS -> isStale(value, properties.pendingTimeout())
                    ? withoutGrade(attempt, AiEvaluationResponse.NOT_EVALUATED,
                            AiEvaluationResponse.REASON_EVALUATION_TIMED_OUT)
                    : withoutGrade(attempt, AiEvaluationResponse.PENDING, null);
        };
        return Optional.of(response);
    }

    /**
     * Whether a pending or held result has waited longer than its timeout, counted from the last time the row
     * was written. A row without any timestamp is never stale: there is nothing to count from.
     * @param value the pending or held row
     * @param timeout how long that state may last
     * @return true when the timeout has passed
     */
    private boolean isStale(LlmCorrectionEntity value, Duration timeout) {
        Instant since = value.getResponseDatetime() != null ? value.getResponseDatetime()
                : value.getCreationDatetime();
        return since != null && since.plus(timeout).isBefore(clock.instant());
    }

    private boolean isReviewStale(LlmCorrectionEntity value) {
        Instant since = value.getResponseDatetime() != null ? value.getResponseDatetime()
                : value.getCreationDatetime();
        if (since == null) {
            return false;
        }
        Instant deadline = since.plus(properties.underReviewTimeout());
        try {
            JsonNode payload = objectMapper.readTree(value.getMessage());
            if (payload != null && payload.path("review_due_at").isTextual()) {
                Instant reviewDeadline = Instant.parse(payload.path("review_due_at").textValue())
                        .plus(properties.underReviewTimeout());
                if (reviewDeadline.isAfter(deadline)) {
                    deadline = reviewDeadline;
                }
            }
        } catch (JsonProcessingException | IllegalArgumentException | java.time.DateTimeException invalid) {
            // Fall back to the configured timeout for unreadable historical data.
            return deadline.isBefore(clock.instant());
        }
        return deadline.isBefore(clock.instant());
    }

    private static AiEvaluationResponse withoutGrade(AttemptEntity attempt, String status, String reason) {
        return AiEvaluationResponse.withoutGrade(UUID.fromString(attempt.getId()),
                UUID.fromString(attempt.getCourseCohortId()), status, reason);
    }

    // The stored message of a NOT_EVALUATED result is {"reason": "NO_CHAT"}; anything else has no usable reason.
    private String notEvaluatedReason(LlmCorrectionEntity evaluation) {
        try {
            JsonNode payload = objectMapper.readTree(evaluation.getMessage());
            return payload != null && payload.path("reason").isTextual() ? payload.path("reason").textValue() : null;
        } catch (JsonProcessingException | IllegalArgumentException unreadable) {
            return null;
        }
    }

    private AiEvaluationResponse project(AttemptEntity attempt, LlmCorrectionEntity evaluation) {
        try {
            JsonNode payload = objectMapper.readTree(evaluation.getMessage());
            if (payload == null || !payload.isObject()) {
                throw new IllegalStateException("Missing stored evaluation payload");
            }
            Integer score = payloadValidator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload);
            UUID attemptId = uuid(payload, "attempt_id");
            UUID cohortId = uuid(payload, "course_cohort_id");
            if (!attemptId.equals(UUID.fromString(attempt.getId()))
                    || !cohortId.equals(UUID.fromString(attempt.getCourseCohortId()))
                    || !uuid(payload, "learner_id").equals(UUID.fromString(attempt.getStudentId()))
                    || evaluation.getResponseDatetime() == null
                    || !Double.valueOf(score.doubleValue()).equals(evaluation.getScore())) {
                throw new IllegalStateException("Inconsistent stored evaluation context");
            }
            // The payload was validated above, so rubric_kind is present and one of the two allowed values.
            return new AiEvaluationResponse(attemptId, cohortId, score, null,
                    uuid(payload, "rubric_version_id"), payload.path("rubric_kind").asText(),
                    evaluation.getResponseDatetime(), dimensions(payload), AiEvaluationResponse.DONE, null);
        } catch (JsonProcessingException | IllegalArgumentException | InvalidLlmEventException invalid) {
            throw new IllegalStateException("Invalid stored evaluation payload", invalid);
        }
    }

    private List<AiEvaluationResponse.Dimension> dimensions(JsonNode payload) {
        List<AiEvaluationResponse.Dimension> dimensions = new ArrayList<>();
        payload.path("dimensions").fields().forEachRemaining(entry -> {
            JsonNode justification = payload.path("justifications").path(entry.getKey());
            // No labels or weights in the event: the key is the label, no weight.
            dimensions.add(new AiEvaluationResponse.Dimension(entry.getKey(), entry.getKey(), null,
                    entry.getValue().intValue(), justification.isTextual() ? justification.textValue() : null));
        });
        return List.copyOf(dimensions);
    }

    private UUID uuid(JsonNode payload, String field) {
        return UUID.fromString(payload.path(field).asText());
    }
}

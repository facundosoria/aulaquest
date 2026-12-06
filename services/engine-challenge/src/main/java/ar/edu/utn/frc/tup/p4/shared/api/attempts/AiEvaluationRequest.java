package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Deferred AI usage evaluation reported by Tema 05 from the Tema 07 tutor rubric.
 *
 * <p>Carries only the score and its provenance: the original Tema 07 event identity travels in
 * {@code sourceEventId} so Motor deduplicates on it, independently of the technical correction
 * idempotency key. Motor keeps its PAR-05/XP calculation; this body never carries XP or factors.
 *
 * @param sourceEventId original Tema 07 event identity, used for idempotent reception
 * @param sourceEventType original Tema 07 result type
 * @param courseCohortId course cohort the evaluated attempt belongs to
 * @param learnerId learner the evaluated attempt belongs to
 * @param aiUsageScore tutor rubric score in [0..100], only for calculated results
 * @param rubricVersionId rubric version behind a calculated score
 * @param occurredAt moment Tema 07 produced the evaluation
 * @param reason terminal explanation for non-evaluated or exhausted results
 * @param retryFrom next retry instant for deferred results
 * @param attemptCount evaluation attempts consumed when retries are exhausted
 */
@SuppressWarnings("PMD.CommentSize")
public record AiEvaluationRequest(
        @NotNull
        @JsonProperty("source_event_id")
        UUID sourceEventId,
        @NotBlank
        @JsonProperty("source_event_type")
        String sourceEventType,
        @NotNull
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,
        @NotNull
        @JsonProperty("learner_id")
        UUID learnerId,
        @Min(0)
        @Max(MAX_AI_SCORE)
        @JsonProperty("score_uso_ia")
        Integer aiUsageScore,
        @JsonProperty("rubric_version_id")
        UUID rubricVersionId,
        @JsonProperty("occurred_at")
        OffsetDateTime occurredAt,
        @JsonProperty("reason")
        String reason,
        @JsonProperty("retry_from")
        OffsetDateTime retryFrom,
        @JsonProperty("attempt_count")
        Integer attemptCount) {

    /** Maximum tutor rubric score accepted from Tema 05. */
    public static final int MAX_AI_SCORE = 100;
}

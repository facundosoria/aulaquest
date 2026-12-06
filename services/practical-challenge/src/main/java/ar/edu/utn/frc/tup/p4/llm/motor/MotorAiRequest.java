package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreUpdate;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/** Projection required by Motor; no chat or private reference.
 * @param sourceEventId original event identity
 * @param sourceEventType accepted source type
 * @param courseCohortId owning cohort
 * @param learnerId student identity
 * @param score raw score, absent without a grade
 * @param rubricVersionId rubric identity, absent without a grade
 * @param occurredAt source time
 * @param reason source reason
 * @param retryFrom source retry instant
 * @param attemptCount source retry count
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MotorAiRequest(
        @JsonProperty("source_event_id") UUID sourceEventId,
        @JsonProperty("source_event_type") String sourceEventType,
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("learner_id") UUID learnerId,
        @JsonProperty("score_uso_ia") Integer score,
        @JsonProperty("rubric_version_id") UUID rubricVersionId,
        @JsonProperty("occurred_at") Instant occurredAt,
        @JsonProperty("reason") String reason,
        @JsonProperty("retry_from") Instant retryFrom,
        @JsonProperty("attempt_count") Integer attemptCount) {

    /** Projects an already validated result into Motor's contract.
     * @param update accepted source result
     * @param detail validated source metadata
     * @return minimal Motor request
     */
    public static MotorAiRequest result(LlmScoreUpdate update, JsonNode detail) {
        return new MotorAiRequest(update.eventId(), update.eventType(), update.courseCohortId(),
                update.learnerId(), update.score(), detail.hasNonNull("rubric_version_id")
                ? UUID.fromString(detail.get("rubric_version_id").asText()) : null,
                update.occurredAt(), detail.hasNonNull("reason") ? detail.get("reason").asText() : null,
                detail.hasNonNull("retry_from") ? Instant.parse(detail.get("retry_from").asText()) : null,
                detail.hasNonNull("attempt_count") ? detail.get("attempt_count").intValue() : null);
    }
}

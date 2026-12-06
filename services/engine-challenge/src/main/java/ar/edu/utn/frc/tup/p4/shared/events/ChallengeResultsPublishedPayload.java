package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload carried by {@link ChallengeEventTypes#CHALLENGE_RESULTS_PUBLISHED} when a professor
 * manually publishes closed attempt results for a node (#614).
 *
 * @param courseId course cohort identifier
 * @param nodeId roadmap node identifier
 * @param challengeId challenge identifier
 * @param studentId student filter when scoped to one student, or {@code null}
 * @param attemptIds identifiers of the attempts published by this call
 * @param publishedBy staff user who triggered the publication
 * @param publishedAt instant when the results were published
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
        "course_id", "node_id", "challenge_id", "student_id",
        "attempt_ids", "published_by", "published_at"
})
@SuppressWarnings("PMD.CommentSize")
public record ChallengeResultsPublishedPayload(
        @JsonProperty("course_id")
        UUID courseId,
        @JsonProperty("node_id")
        UUID nodeId,
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("student_id")
        UUID studentId,
        @JsonProperty("attempt_ids")
        List<UUID> attemptIds,
        @JsonProperty("published_by")
        UUID publishedBy,
        @JsonProperty("published_at")
        Instant publishedAt) {
}

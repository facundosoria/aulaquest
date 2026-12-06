package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.UUID;

/**
 * Payload shared by {@link ChallengeEventTypes#CHALLENGE_COMPLETED} and
 * {@link ChallengeEventTypes#CHALLENGE_ABORTED}. Both events carry the same
 * shape so every consumer reads the fields it needs and ignores the rest.
 *
 * @param resources coins, experience, lives and items to apply
 * @param userId student who took the attempt
 * @param courseId course context
 * @param nodeId Roadmap node the attempt was opened from
 * @param attemptId closed attempt
 * @param challengeId challenge identity
 * @param challengeVersion challenge version number the attempt was pinned to
 * @param challengeType attempt type: {@code NORMAL}, {@code LIVES} or {@code LLM}
 * @param contentType {@code THEORETICAL} or {@code PRACTICAL}
 * @param difficulty {@code BASIC}, {@code MEDIUM} or {@code ADVANCED}
 * @param mandatory whether the challenge is mandatory
 * @param performedByUserId who caused the closure; null for system closures
 * @param performedByRole {@code STUDENT}, {@code PROFESSOR}, {@code ADMIN} or {@code SYSTEM}
 * @param result academic outcome of the attempt
 * @param ideTutorial {@code true} only when the challenge is the IDE tutorial; omitted otherwise
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({
    "resources", "id_user", "id_course", "id_node", "id_attempt", "challenge_id",
    "challenge_version", "challenge_type", "content_type", "difficulty", "mandatory",
    "performed_by_user_id", "performed_by_role", "result", "ide_tutorial"})
@SuppressWarnings("PMD.CommentSize")
public record ChallengeClosurePayload(
        @JsonProperty("resources")
        ChallengeClosureResources resources,
        @JsonProperty("id_user")
        UUID userId,
        @JsonProperty("id_course")
        UUID courseId,
        @JsonProperty("id_node")
        UUID nodeId,
        @JsonProperty("id_attempt")
        UUID attemptId,
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("challenge_version")
        Integer challengeVersion,
        @JsonProperty("challenge_type")
        String challengeType,
        @JsonProperty("content_type")
        String contentType,
        @JsonProperty("difficulty")
        String difficulty,
        @JsonProperty("mandatory")
        boolean mandatory,
        @JsonProperty("performed_by_user_id")
        UUID performedByUserId,
        @JsonProperty("performed_by_role")
        String performedByRole,
        @JsonProperty("result")
        ChallengeClosureResult result,
        @JsonProperty("ide_tutorial") @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean ideTutorial) {
}

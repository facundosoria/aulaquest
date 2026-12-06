package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload carried by {@link ChallengeEventTypes#CHALLENGE_ARCHIVED} when a draft
 * or published challenge is archived.
 *
 * @param challengeId challenge identifier
 * @param archivedAt instant when the challenge was archived
 * @param performedByUserId user who archived the challenge (optional)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"challenge_id", "archived_at", "performed_by_user_id"})
@SuppressWarnings("PMD.CommentSize")
public record ChallengeArchivedPayload(
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("archived_at")
        Instant archivedAt,
        @JsonProperty("performed_by_user_id")
        UUID performedByUserId) {
}

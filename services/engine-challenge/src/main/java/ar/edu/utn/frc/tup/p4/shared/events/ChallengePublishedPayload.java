package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload carried by {@link ChallengeEventTypes#CHALLENGE_PUBLISHED} when a draft challenge is published.
 *
 * @param challengeId challenge identifier
 * @param organizationId organization that owns the challenge
 * @param publishedAt instant when the challenge was published
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"challenge_id", "organization_id", "published_at"})
@SuppressWarnings("PMD.CommentSize")
public record ChallengePublishedPayload(
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("organization_id")
        UUID organizationId,
        @JsonProperty("published_at")
        Instant publishedAt) {
}

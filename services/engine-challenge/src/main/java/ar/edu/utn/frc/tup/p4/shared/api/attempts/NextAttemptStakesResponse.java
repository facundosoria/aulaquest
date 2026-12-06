package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/** Predicted stake of the next NORMAL attempt per requested challenge (issue #536).
 * @param data response body
 */
public record NextAttemptStakesResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        Data data) {

    /** Results in request order.
     * @param challenges one entry per requested challenge, duplicates included
     */
    @Schema(name = "NextAttemptStakesData")
    public record Data(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            List<Entry> challenges) {
    }

    /** Stake of the next NORMAL attempt of one challenge. All values are null when the challenge is
     * unknown, belongs to another organization, or cannot be opened.
     * @param challengeId requested challenge
     * @param lifeAtStake whether the next attempt would put a life at stake, or null when unknown
     * @param attemptNumber number the next attempt would receive in the NORMAL series, or null
     * @param effectiveRetries series allowance the next attempt would carry, or null
     */
    @SuppressWarnings("PMD.CommentSize")
    @Schema(name = "NextAttemptStake")
    public record Entry(
            @JsonProperty("challenge_id")
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            UUID challengeId,
            @JsonProperty("life_at_stake")
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
            Boolean lifeAtStake,
            @JsonProperty("attempt_number")
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
            Integer attemptNumber,
            @JsonProperty("effective_retries")
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
            Integer effectiveRetries) {
    }
}

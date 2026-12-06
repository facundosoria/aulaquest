package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Challenges whose next NORMAL attempt stake Roadmap asks about (issue #536).
 * @param challenges challenges in response order
 */
public record NextAttemptStakesRequest(
        @NotEmpty
        @Size(min = 1, max = MAX_CHALLENGES)
        List<@NotNull @Valid Challenge> challenges) {
    /** Maximum number of challenges accepted in one request. */
    public static final int MAX_CHALLENGES = 100;

    /** One challenge and the node retry override the Roadmap gate would report for it.
     * @param challengeId challenge identity
     * @param allowedRetries node override of {@code custom_parameters.allowed_retries}, or null when the
     *     pinned version decides
     */
    @SuppressWarnings("PMD.CommentSize")
    @Schema(name = "NextAttemptStakesChallenge")
    public record Challenge(
            @JsonProperty("challenge_id")
            @NotNull
            UUID challengeId,
            @JsonProperty("allowed_retries")
            @PositiveOrZero
            Integer allowedRetries) {
    }
}

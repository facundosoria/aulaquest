package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Bounded list of attempt identifiers to look up.
 * @param attemptIds identifiers in response order
 */
public record AttemptStatusBatchRequest(
        @JsonProperty("attempt_ids")
        @NotEmpty
        @Size(min = 1, max = MAX_ATTEMPT_IDS)
        List<@NotNull UUID> attemptIds) {
    /** Maximum number of attempt identifiers accepted in one request. */
    public static final int MAX_ATTEMPT_IDS = 100;
}

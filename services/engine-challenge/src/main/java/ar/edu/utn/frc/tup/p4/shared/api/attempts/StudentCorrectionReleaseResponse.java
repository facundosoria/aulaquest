package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** Student correction release decision for a single theoretical attempt.
 * @param attemptId attempt identifier
 * @param challengeId challenge identifier
 * @param correctionRelease release policy of the pinned version
 * @param correctionVisible whether the student can see the full correction
 */
public record StudentCorrectionReleaseResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("attempt_id")
        UUID attemptId,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("correction_release")
        CorrectionRelease correctionRelease,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("correction_visible")
        boolean correctionVisible) {
}

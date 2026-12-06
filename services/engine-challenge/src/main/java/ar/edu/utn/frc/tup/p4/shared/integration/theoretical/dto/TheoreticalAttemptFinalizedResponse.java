package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Tema 04's authoritative submission timestamp for an attempt.
 *
 * @param attemptId Motor attempt identifier
 * @param finalized whether Tema 04 froze the attempt
 * @param submissionDatetime authoritative submission time
 * @param awaitingManualCorrection whether the submission waits for a professor; null from a provider
 *     that predates the field, read as false
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record TheoreticalAttemptFinalizedResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("finalized")
        boolean finalized,

        @JsonProperty("submission_datetime")
        Instant submissionDatetime,

        @JsonProperty("awaiting_manual_correction")
        Boolean awaitingManualCorrection) {

    /** Whether Tema 04 reports a submission still waiting for a professor.
     * @return true only when the provider says so explicitly
     */
    public boolean awaitsManualCorrection() {
        return finalized && Boolean.TRUE.equals(awaitingManualCorrection);
    }
}

package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * The acknowledgment of a registered run observation: the run the server stored as
 * its own fact and when it recorded it. The same run reported again keeps the first
 * observation instant, so the registration is idempotent.
 *
 * @param runId the run that was observed
 * @param observedAt when the server stored the observation
 */
@SuppressWarnings("PMD.CommentSize")
public record RunObservationResponse(
        @JsonProperty("run_id") String runId,
        @JsonProperty("observed_at") Instant observedAt) {
}

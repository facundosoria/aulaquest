package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Backup existence answer for Motor: whether an attempt has been finalized
 * (submitted), with no detail on the code delivered. It exists for when the
 * {@code AttemptFinalized} event is lost, mirroring the challenge-side
 * {@code ChallengeContentExistsResponse} for the attempt lifecycle.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AttemptFinalizedResponse {

    /**
     * The attempt id.
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * Whether the attempt has been finalized (submitted).
     */
    private boolean finalized;

    /**
     * The submission date and time of the attempt, null while in progress.
     */
    @JsonProperty("submission_datetime")
    private Instant submissionDatetime;
}

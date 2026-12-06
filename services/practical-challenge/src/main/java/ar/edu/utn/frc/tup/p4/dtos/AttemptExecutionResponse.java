package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Outcome of submitting an attempt's solution for sandbox execution. The
 * sandbox's own execution id is not returned here: in asynchronous mode
 * dispatch happens transitively inside the engine's evaluation, and its
 * result is not known synchronously.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AttemptExecutionResponse {

    /**
     * The id of the attempt submitted.
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * Outcome of the evaluation triggered by this submission.
     */
    private EngineResultStatus status;

    /**
     * The date and time the attempt was frozen as submitted.
     */
    @JsonProperty("submission_datetime")
    private Instant submissionDatetime;
}

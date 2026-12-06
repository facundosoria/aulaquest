package ar.edu.utn.frc.tup.p4.demo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Result of running a demo scenario: a new attempt that is already submitted and corrected.
 *
 * @param scenarioId the scenario that was run
 * @param attemptId the attempt it created
 * @param correctionPath path to read the correction of the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record DemoScenarioRunResponse(@JsonProperty("scenario_id") String scenarioId,
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("correction_path") String correctionPath) {
}

package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationOutcome;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationReport;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Answer of the migration: whether it was a dry run and what happened to each challenge. A challenge that failed is
 * reported here, it never hides the outcome of the rest of the batch.
 *
 * @param dryRun whether the run only reported the changes
 * @param outcomes one entry per challenge
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionMigrationRunResponse(@JsonProperty("dry_run") boolean dryRun,
        @JsonProperty("outcomes") List<Outcome> outcomes) {

    /**
     * Copies one report into the wire shape.
     * @param report the report
     * @return the response
     */
    public static CompositionMigrationRunResponse of(CompositionMigrationReport report) {
        return new CompositionMigrationRunResponse(report.dryRun(),
                report.outcomes().stream().map(Outcome::of).toList());
    }

    /**
     * One processed challenge.
     * @param challengeId the challenge
     * @param outcome what happened
     * @param reason the stable reason
     * @param detail a safe sentence for an operator
     * @param testsSha the tests commit the outcome refers to
     */
    public record Outcome(@JsonProperty("challenge_id") String challengeId,
            @JsonProperty("outcome") String outcome,
            @JsonProperty("reason") String reason,
            @JsonProperty("detail") String detail,
            @JsonProperty("tests_sha") String testsSha) {

        /**
         * Copies one outcome into the wire shape.
         * @param outcome the outcome
         * @return the wire entry
         */
        public static Outcome of(CompositionMigrationOutcome outcome) {
            return new Outcome(outcome.challengeId(), outcome.status().name(), outcome.reason(), outcome.detail(),
                    outcome.testsSha());
        }
    }
}

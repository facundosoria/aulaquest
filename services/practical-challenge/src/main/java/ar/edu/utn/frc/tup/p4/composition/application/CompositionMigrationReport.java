package ar.edu.utn.frc.tup.p4.composition.application;

import java.util.List;

/**
 * What one run of the unpublished composition migration reports, one entry per challenge in the batch. A challenge
 * that fails never stops the rest, so a run that could not finish every challenge still answers every one of them.
 *
 * @param dryRun whether the run only reported what it would change
 * @param outcomes one entry per challenge, in the order they were processed
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionMigrationReport(boolean dryRun, List<CompositionMigrationOutcome> outcomes) {

    /** Copies the outcomes. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public CompositionMigrationReport {
        outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
    }
}

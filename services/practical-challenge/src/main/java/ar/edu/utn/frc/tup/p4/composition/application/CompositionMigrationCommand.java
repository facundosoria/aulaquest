package ar.edu.utn.frc.tup.p4.composition.application;

import java.util.List;

/**
 * The batch an operator asks the migration to process.
 *
 * @param dryRun whether to report the changes without writing or committing anything
 * @param challengeIds the challenges to process, or an empty list for every challenge of the deployment
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionMigrationCommand(boolean dryRun, List<String> challengeIds) {

    /** Copies the challenge ids. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public CompositionMigrationCommand {
        challengeIds = challengeIds == null ? List.of() : List.copyOf(challengeIds);
    }
}

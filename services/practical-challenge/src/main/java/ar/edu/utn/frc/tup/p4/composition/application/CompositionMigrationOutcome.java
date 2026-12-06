package ar.edu.utn.frc.tup.p4.composition.application;

/**
 * What the migration did, or refused to do, for one challenge.
 *
 * @param challengeId the challenge
 * @param status what happened
 * @param reason a stable {@link CompositionMigrationReason} value, or the name of the composition error code that
 *        refused the challenge
 * @param detail a safe sentence for an operator; it never carries repository content or credentials
 * @param testsSha the tests commit the outcome refers to, null when none was read
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionMigrationOutcome(String challengeId, Status status, String reason, String detail,
        String testsSha) {

    /** The result of one challenge. */
    public enum Status {

        /** The composition was committed on the tests branch. */
        MIGRATED,

        /** A dry run would have committed the composition. */
        WOULD_MIGRATE,

        /** The challenge was deliberately left alone. */
        SKIPPED,

        /** The challenge needs a human because the migration could not be applied. */
        FAILED
    }
}

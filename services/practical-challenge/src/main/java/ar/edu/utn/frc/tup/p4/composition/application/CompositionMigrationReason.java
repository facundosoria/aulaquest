package ar.edu.utn.frc.tup.p4.composition.application;

/**
 * Stable reasons the unpublished composition migration reports for one challenge. The reason of a failure that comes
 * from a rule of the composition keeps the name of its error code, so an operator can look it up in the API contract.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.DataClass"})
public final class CompositionMigrationReason {

    /** The composition was written on the tests branch. */
    public static final String MIGRATED = "MIGRATED";

    /** The challenge has a publication, so its commit stays frozen. */
    public static final String PUBLISHED = "PUBLISHED";

    /** The challenge was never published and its tests branch already carries the derived files. */
    public static final String ALREADY_MIGRATED = "ALREADY_MIGRATED";

    /** The challenge has no public composition. */
    public static final String NO_COMPOSITION = "NO_COMPOSITION";

    /** The challenge has no private evaluation file. */
    public static final String NO_EVALUATION = "NO_EVALUATION";

    /** The evaluation does not select the components that are graded. */
    public static final String NO_SELECTED_COMPONENTS = "NO_SELECTED_COMPONENTS";

    /** The public composition cannot be read. */
    public static final String INVALID_COMPOSITION = "INVALID_COMPOSITION";

    /** The private evaluation cannot be read. */
    public static final String INVALID_EVALUATION = "INVALID_EVALUATION";

    /** An evaluation entry names a component the public composition does not declare. */
    public static final String UNMAPPED_COMPONENT = "UNMAPPED_COMPONENT";

    /** The tests branch holds the grading file in more than one place. */
    public static final String GRADING_FILE_AMBIGUOUS = "GRADING_FILE_AMBIGUOUS";

    /** The tests branch does not exist, so there is nothing to rewrite. */
    public static final String NO_TESTS_BRANCH = "NO_TESTS_BRANCH";

    /** Only the legacy {@code test} branch exists; the next save moves it to the canonical branch. */
    public static final String LEGACY_TESTS_BRANCH = "LEGACY_TESTS_BRANCH";

    /** The challenge repository is not provisioned yet. */
    public static final String REPOSITORY_NOT_READY = "REPOSITORY_NOT_READY";

    /** The identified challenge does not exist. */
    public static final String CHALLENGE_NOT_FOUND = "CHALLENGE_NOT_FOUND";

    /** The institutional template configuration of the organization cannot be resolved. */
    public static final String ORGANIZATION_UNAVAILABLE = "ORGANIZATION_UNAVAILABLE";

    /** The Git provider cannot prepare a commit and move a ref with compare-and-swap. */
    public static final String UNSUPPORTED_PROVIDER = "UNSUPPORTED_PROVIDER";

    /** An attempt was graded with the current tests commit, so moving it would make the attempt look outdated. */
    public static final String ATTEMPTS_PIN_TESTS = "ATTEMPTS_PIN_TESTS";

    /** A READY bug-fixing or refactoring baseline is bound to the current tests commit. */
    public static final String BASELINE_PINNED = "BASELINE_PINNED";

    /** The tests ref moved between the read and the compare-and-swap update. */
    public static final String TESTS_REF_MOVED = "TESTS_REF_MOVED";

    /** Another template write holds the guard of the challenge. */
    public static final String WRITE_IN_FLIGHT = "WRITE_IN_FLIGHT";

    /** The commit was created but the ledger did not finalize it; the pending write needs operator recovery. */
    public static final String READ_MODEL_NOT_FINALIZED = "READ_MODEL_NOT_FINALIZED";

    /** The commit could not be created or the ref could not be moved. */
    public static final String WRITE_FAILED = "WRITE_FAILED";

    /** A classic hidden test of a stack challenge clashes with a different file under its backend component. */
    public static final String HIDDEN_TEST_PATH_CONFLICT = "HIDDEN_TEST_PATH_CONFLICT";

    /** The challenge failed with an error the migration does not classify. */
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private CompositionMigrationReason() {
    }
}

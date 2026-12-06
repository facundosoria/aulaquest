package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Outcome of a safe cleanup of an attempt-owned student repository. Only an
 * {@link Status#DELETED} or {@link Status#ABSENT} result confirms the cleanup;
 * {@link Status#PRESERVED} is a terminal, truthful refusal to delete because the
 * ownership or the absence of student work could not be proven.
 *
 * @param status what happened to the repository
 * @param reason stable reason when the repository was preserved, otherwise null
 * @param repositoryId provider identifier observed, null when the repository is absent
 */
@SuppressWarnings("PMD.CommentSize")
public record StudentRepositoryCleanupResult(Status status, String reason, String repositoryId) {

    /** What happened to the repository. */
    public enum Status {

        /** The repository was deleted by this call. */
        DELETED,

        /** The repository did not exist, so the cleanup is idempotently confirmed. */
        ABSENT,

        /** The repository exists but was preserved because the delete could not be proven safe. */
        PRESERVED
    }

    /** Reason: the repository contains commits, branches or tags beyond its provisioning snapshot. */
    public static final String HAS_STUDENT_WORK = "REPOSITORY_HAS_STUDENT_WORK";

    /** Reason: the ownership marker, organization, name or provider identity did not match. */
    public static final String OWNERSHIP_UNPROVEN = "OWNERSHIP_UNPROVEN";

    /**
     * A confirmed cleanup because the repository does not exist.
     * @return the absent result
     */
    public static StudentRepositoryCleanupResult absent() {
        return new StudentRepositoryCleanupResult(Status.ABSENT, null, null);
    }

    /**
     * A confirmed cleanup because the repository was deleted.
     * @param repositoryId provider identifier of the deleted repository
     * @return the deleted result
     */
    public static StudentRepositoryCleanupResult deleted(String repositoryId) {
        return new StudentRepositoryCleanupResult(Status.DELETED, null, repositoryId);
    }

    /**
     * A terminal preservation of the repository.
     * @param reason stable reason
     * @param repositoryId provider identifier observed
     * @return the preserved result
     */
    public static StudentRepositoryCleanupResult preserved(String reason, String repositoryId) {
        return new StudentRepositoryCleanupResult(Status.PRESERVED, reason, repositoryId);
    }
}

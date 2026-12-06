package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.Optional;

/**
 * Resolves the server-observed diff between two accepted Git commit heads
 * (CON-105).
 */
@SuppressWarnings("PMD.CommentSize")
public interface GitPushComparisonPort {

    /**
     * Reads the provider's current delivery branch head for a repository.
     * @param repositoryId provider repository id, for GitHub {@code owner/name}
     * @param courseCohortId cohort used to mint the repository-scoped credential
     * @return the full commit SHA, or empty when the branch is absent or unreadable
     */
    default Optional<String> readMainHead(String repositoryId, String courseCohortId) {
        return Optional.empty();
    }

    /**
     * Whether the evidence skips the provider confirmation of an accepted head and relies on the proxy's own
     * observation of the push report (local demo upstream without a provider API).
     * @return true when {@link #readMainHead} must not be required
     */
    default boolean skipsProviderConfirmation() {
        return false;
    }

    /**
     * Compares the two heads in the trusted repository of the attempt.
     * @param repositoryId provider repository id, for GitHub {@code owner/name}
     * @param courseCohortId cohort used to mint the repository-scoped credential
     * @param oldSha head before the accepted update
     * @param newSha head after the accepted update
     * @return the observed diff facts
     */
    GitPushDelta compare(String repositoryId, String courseCohortId, String oldSha, String newSha);
}

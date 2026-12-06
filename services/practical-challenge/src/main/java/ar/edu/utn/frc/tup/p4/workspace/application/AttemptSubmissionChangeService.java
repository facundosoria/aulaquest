package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Tells whether the frozen submission of an attempt differs from the verified starting commit of its repository.
 * It compares the root Git trees, not the commit ids: a submission made of an empty commit has a new commit id and
 * the very same tree, and it contains no work of the student. Read-only; never used to authorize anything.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException"})
public class AttemptSubmissionChangeService {

    /** Full Git commit sha, the only form compared. */
    private static final String COMMIT_SHA_PATTERN = "[0-9a-fA-F]{40}";

    /** Copies the evaluator context in a short read transaction. */
    private final AttemptSubmissionContextQuery contextQuery;

    /** Configured provider adapters. */
    private final GitProviderFactory providers;

    /** Existing bounded provider retry policy. */
    private final WorkspaceRetryPolicy retry;

    /**
     * Whether the attempt submitted exactly the tree it started from.
     * @param attemptId the attempt being graded
     * @return {@code true} when the student changed nothing, {@code false} when the trees differ, and empty when
     *         it cannot be proven (no frozen submission, no verified base, no provider or a provider failure)
     */
    public Optional<Boolean> findUnchanged(String attemptId) {
        try {
            var context = contextQuery.readForEvaluation(attemptId);
            String baseSha = context.baseSha();
            String submittedSha = context.metadata().submittedSha();
            if (baseSha == null || submittedSha == null || !baseSha.matches(COMMIT_SHA_PATTERN)
                    || !submittedSha.matches(COMMIT_SHA_PATTERN)) {
                return Optional.empty();
            }
            if (baseSha.equalsIgnoreCase(submittedSha)) {
                return Optional.of(Boolean.TRUE);
            }
            if (context.config() == null) {
                return Optional.empty();
            }
            var provider = providers.getProvider(context.config().providerType());
            String baseTree = retry.execute(() -> provider.resolveRef(context.config(), context.repositoryUrl(),
                    baseSha)).treeSha();
            String submittedTree = retry.execute(() -> provider.resolveRef(context.config(),
                    context.repositoryUrl(), submittedSha)).treeSha();
            if (baseTree == null || submittedTree == null) {
                return Optional.empty();
            }
            return Optional.of(baseTree.equalsIgnoreCase(submittedTree));
        } catch (RuntimeException unavailable) {
            // Fail open on purpose: an unreadable provider must not turn into a zero grade for real work.
            log.warn("Submission change of attempt {} could not be determined: {}", attemptId,
                    unavailable.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}

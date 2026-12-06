package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.List;

/**
 * Server-observed diff of an accepted ref update.
 *
 * @param commitCount commits introduced by the new head
 * @param changedFiles changed repository-relative paths
 * @param fileDeltas changed paths with their individual line totals
 * @param addedLines added lines
 * @param removedLines removed lines
 * @param complete whether the provider proved the complete changed-file set
 */
@SuppressWarnings("PMD.CommentSize")
public record GitPushDelta(long commitCount, List<String> changedFiles, List<FileDelta> fileDeltas,
        long addedLines, long removedLines, boolean complete) {

    /** Keeps the changed-file list immutable. */
    public GitPushDelta {
        changedFiles = List.copyOf(changedFiles);
        fileDeltas = List.copyOf(fileDeltas);
    }

    /**
     * Creates an unavailable diff for a ref change without two commit heads.
     * @return an explicitly incomplete empty diff
     */
    public static GitPushDelta unavailable() {
        return new GitPushDelta(0, List.of(), List.of(), 0, 0, false);
    }

    /**
     * Provider-observed line totals for one changed path.
     * @param path repository-relative path
     * @param addedLines added lines
     * @param removedLines removed lines
     */
    public record FileDelta(String path, long addedLines, long removedLines) {
    }
}

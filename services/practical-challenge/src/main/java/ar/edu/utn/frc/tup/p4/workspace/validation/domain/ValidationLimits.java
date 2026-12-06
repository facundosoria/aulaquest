package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;

import java.util.Set;

/**
 * Bounds of one validation: what a template may contain and how much the validation itself may read.
 *
 * @param maxFiles most files in one branch
 * @param maxFileBytes largest single file
 * @param maxTotalBytes largest sum of the files of one branch
 * @param maxDepth deepest folder nesting of a path
 * @param maxPathLength longest path, in characters
 * @param maxSegmentLength longest path segment, in characters
 * @param maxBlobReads most files whose content the validation reads
 * @param maxReadBytes largest file whose content the validation reads
 * @param timeBudgetMillis time the whole validation may take
 * @param errorDirectories generated or dependency folders that are an ERROR when versioned
 * @param warnDirectories generated or editor folders that are a WARN when versioned
 */
@SuppressWarnings("PMD.CommentSize")
public record ValidationLimits(int maxFiles, long maxFileBytes, long maxTotalBytes, int maxDepth,
        int maxPathLength, int maxSegmentLength, int maxBlobReads, int maxReadBytes, long timeBudgetMillis,
        Set<String> errorDirectories, Set<String> warnDirectories) {

    /**
     * Copies the folder sets so the limits stay immutable.
     * @param maxFiles most files in one branch
     * @param maxFileBytes largest single file
     * @param maxTotalBytes largest sum of the files of one branch
     * @param maxDepth deepest folder nesting of a path
     * @param maxPathLength longest path, in characters
     * @param maxSegmentLength longest path segment, in characters
     * @param maxBlobReads most files whose content the validation reads
     * @param maxReadBytes largest file whose content the validation reads
     * @param timeBudgetMillis time the whole validation may take
     * @param errorDirectories generated or dependency folders that are an ERROR when versioned
     * @param warnDirectories generated or editor folders that are a WARN when versioned
     */
    public ValidationLimits {
        errorDirectories = Set.copyOf(errorDirectories);
        warnDirectories = Set.copyOf(warnDirectories);
    }

    /**
     * Tells whether the inventory of a branch is within the bounds of files, size of a file and total size. It reads
     * only the listing, so it can run before any content is downloaded.
     * @param tree the inventory of a branch
     * @return true when the branch is small enough to be read
     */
    public boolean allows(TemplateTree tree) {
        if (tree.entries().size() > maxFiles) {
            return false;
        }
        long total = 0;
        for (GitTreeEntry entry : tree.entries()) {
            long size = entry.sizeBytes() == null ? 0 : entry.sizeBytes();
            if (size > maxFileBytes) {
                return false;
            }
            total += size;
        }
        return total <= maxTotalBytes;
    }
}

package ar.edu.utn.frc.tup.p4.vpcr.diff;

import java.util.List;
import java.util.Objects;

/** Pure, deterministic unified-diff computation for VPCR review content. */
public final class ReviewDiffService {
    /** Maximum number of files in one review. */
    public static final int MAX_FILES = ReviewDiffLimits.MAX_FILES;
    /** Maximum number of lines per file. */
    public static final int MAX_LINES = ReviewDiffLimits.MAX_LINES;
    /** Maximum UTF-8 bytes per file. */
    public static final int MAX_BYTES = ReviewDiffLimits.MAX_BYTES;
    /** Internal diff algorithm. */
    private final ReviewDiffAlgorithm algorithm;

    /** Creates the default diff service. */
    public ReviewDiffService() {
        this(new ReviewDiffAlgorithm());
    }

    ReviewDiffService(ReviewDiffAlgorithm diffAlgorithm) {
        this.algorithm = Objects.requireNonNull(diffAlgorithm, "diffAlgorithm");
    }

    /** Computes one file diff.
     * @param input source and target contents
     * @return structured file diff
     */
    public FileDiff diff(DiffInput input) {
        return algorithm.diff(input);
    }

    /** Computes sorted diffs and enforces the file-count limit.
     * @param inputs file inputs
     * @return sorted immutable diffs
     */
    public List<FileDiff> diff(List<DiffInput> inputs) {
        return algorithm.diff(inputs);
    }

    /** Validates and returns a repository-relative path.
     * @param path candidate path
     * @return validated path
     */
    public static String safePath(String path) {
        if (path == null || path.isBlank() || path.startsWith("/") || path.startsWith("\\")
                || path.matches("^[A-Za-z]:.*") || path.contains("\\")
                || path.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("unsafe relative path");
        }
        String[] parts = path.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IllegalArgumentException("unsafe relative path");
            }
        }
        return path;
    }
}

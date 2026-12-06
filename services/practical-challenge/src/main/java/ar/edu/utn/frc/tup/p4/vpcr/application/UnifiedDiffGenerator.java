package ar.edu.utn.frc.tup.p4.vpcr.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionDiff;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import org.springframework.stereotype.Component;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Adapts structured VPCR diffs to the workspace submission format. */
@Component
public final class UnifiedDiffGenerator {
    /** Initial capacity for rendered patches. */
    private static final int PATCH_BUFFER_CAPACITY = 128;
    /** Structured diff engine shared by workspace and VPCR paths. */
    private final ReviewDiffService reviewDiffService;

    /** Creates the generator with the default structured diff service. */
    public UnifiedDiffGenerator() {
        this(new ReviewDiffService());
    }

    /** Creates the generator with a structured diff service.
     * @param diffService structured diff service
     */
    public UnifiedDiffGenerator(ReviewDiffService diffService) {
        this.reviewDiffService = diffService;
    }

    /** Generates a submission diff without persisting it.
     * @param original original file contents
     * @param modified modified file contents
     * @return submission diff
     */
    public SubmissionDiff generateDiff(Map<String, String> original, Map<String, String> modified) {
        if (original == null || modified == null) {
            throw new IllegalArgumentException("file maps cannot be null");
        }
        Set<String> allFiles = new TreeSet<>();
        allFiles.addAll(original.keySet());
        allFiles.addAll(modified.keySet());

        List<SubmissionFileChange> changedFiles = new ArrayList<>();
        for (String path : allFiles) {
            String oldContent = original.get(path);
            String newContent = modified.get(path);

            if (oldContent != null && original.containsKey(path) && modified.containsKey(path)
                    && java.util.Objects.equals(oldContent, newContent)) {
                continue;
            }

            changedFiles.add(createDiffFile(path, oldContent, newContent));
        }

        return new SubmissionDiff(changedFiles, false);
    }

    /** Converts one changed path to the workspace domain representation.
     * @param path relative path
     * @param oldContent original content
     * @param newContent modified content
     * @return changed file
     */
    private SubmissionFileChange createDiffFile(String path, String oldContent, String newContent) {
        boolean isAdded = oldContent == null;
        boolean isRemoved = newContent == null;

        String status = "MODIFIED";
        if (isAdded) {
            status = "ADDED";
        } else if (isRemoved) {
            status = "REMOVED";
        }

        FileDiff fileDiff = reviewDiffService.diff(new DiffInput(path, oldContent, newContent));
        String patch = renderPatch(fileDiff);

        int additions = fileDiff.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                .mapToInt(line -> line.type() == DiffLineType.ADD ? 1 : 0).sum();
        int deletions = fileDiff.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                .mapToInt(line -> line.type() == DiffLineType.DELETE ? 1 : 0).sum();
        return new SubmissionFileChange(path, null, SubmissionFileChangeStatus.valueOf(status),
            additions, deletions, patch);
    }

    /** Renders a structured diff as a unified patch.
     * @param fileDiff structured diff
     * @return unified patch
     */
    private String renderPatch(FileDiff fileDiff) {
        StringBuilder sb = new StringBuilder(PATCH_BUFFER_CAPACITY);
        sb.append("--- %s%n+++ %s%n".formatted(fileDiff.path(), fileDiff.path()));
        for (Hunk hunk : fileDiff.hunks()) {
            sb.append("@@ -").append(hunk.oldStart()).append(',').append(hunk.oldCount())
                    .append(" +").append(hunk.newStart()).append(',').append(hunk.newCount())
                    .append(" @@\n");
            for (DiffLine line : hunk.lines()) {
                String prefix = line.type() == DiffLineType.CONTEXT ? " "
                        : line.type() == DiffLineType.ADD ? "+" : "-";
                sb.append(prefix).append(line.content()).append('\n');
                if (line.noNewlineAtEndOfFile()) {
                    sb.append("\\ No newline at end of file\n");
                }
            }
        }
        return sb.toString();
    }
}

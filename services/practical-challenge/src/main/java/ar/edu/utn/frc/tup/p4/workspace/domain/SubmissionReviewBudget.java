package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import java.nio.charset.StandardCharsets;

/** Per-read budget shared by the provider and its defensive response projection. */
public final class SubmissionReviewBudget {
    /** Maximum files accepted in this read. */
    private final int maxFiles;
    /** Maximum UTF-8 bytes in one file. */
    private final int maxFileBytes;
    /** Maximum cumulative UTF-8 bytes. */
    private final int maxTotalBytes;
    /** Number of accepted files. */
    private int fileCount;
    /** Cumulative bytes of accepted content. */
    private long totalBytes;

    /**
     * Creates an isolated review budget from typed configuration.
     * @param files the maximum number of files
     * @param fileBytes the maximum bytes in one file
     * @param total the cumulative maximum bytes
     */
    public SubmissionReviewBudget(int files, int fileBytes, int total) {
        if (files <= 0 || fileBytes <= 0 || total <= 0) {
            throw new WorkspaceNotConfiguredException("Submission review limits must be positive");
        }
        maxFiles = files;
        maxFileBytes = fileBytes;
        maxTotalBytes = total;
    }

    /**
     * Rejects the next blob before fetching it when the file budget is exhausted.
     */
    public void requireFileSlot() {
        if (fileCount >= maxFiles) {
            throw new SubmissionReviewTooLargeException();
        }
    }

    /**
     * Accounts for UTF-8 content without returning a partially accepted tree.
     * @param content the textual file content
     */
    public void accept(String content) {
        requireFileSlot();
        int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > maxFileBytes || totalBytes + bytes > maxTotalBytes) {
            throw new SubmissionReviewTooLargeException();
        }
        fileCount++;
        totalBytes += bytes;
    }
}

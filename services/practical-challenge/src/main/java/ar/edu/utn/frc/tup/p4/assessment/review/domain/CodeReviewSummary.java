package ar.edu.utn.frc.tup.p4.assessment.review.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A professor's summary grouping one or more published code review comments of an attempt.
 *
 * <p>Summaries use an integer {@code version} starting at {@code 1} for optimistic concurrency
 * and are logically deleted by setting {@code deletedAt} and {@code deletedBy}.
 *
 * @param summaryId the summary identifier
 * @param attemptId the attempt
 * @param authorId the professor who wrote the summary
 * @param title optional short title, up to 120 characters
 * @param body summary text, 1..5000 characters
 * @param version optimistic concurrency version, starting at 1
 * @param createdAt when it was created
 * @param updatedAt the last update
 * @param deletedAt when it was logically deleted, or null
 * @param deletedBy who logically deleted it, or null
 * @param commentIds ordered comment identifiers grouped by this summary
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeReviewSummary(UUID summaryId, String attemptId, String authorId, String title, String body,
        int version, Instant createdAt, Instant updatedAt, Instant deletedAt, String deletedBy,
        List<UUID> commentIds) {

    /**
     * Defensive copy of {@code commentIds}.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public CodeReviewSummary {
        commentIds = commentIds == null ? List.of() : List.copyOf(commentIds);
    }

    /**
     * Creates a live (non-deleted) summary.
     * @param summaryId the summary identifier
     * @param attemptId the attempt
     * @param authorId the professor who wrote the summary
     * @param title optional short title
     * @param body summary text
     * @param version optimistic concurrency version
     * @param createdAt when it was created
     * @param updatedAt the last update
     * @param commentIds ordered comment identifiers
     */
    public CodeReviewSummary(UUID summaryId, String attemptId, String authorId, String title, String body,
            int version, Instant createdAt, Instant updatedAt, List<UUID> commentIds) {
        this(summaryId, attemptId, authorId, title, body, version, createdAt, updatedAt, null, null, commentIds);
    }
}

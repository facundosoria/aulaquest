package ar.edu.utn.frc.tup.p4.inline.web.dto;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Grade of an inline attempt. It never carries the answer key.
 * @param attemptId the attempt id
 * @param status {@code IN_PROGRESS} before the freeze, {@code GRADED} after
 * @param quality the quality from 0 to 100, null before the freeze
 * @param submittedAt the instant the attempt was frozen, null before
 * @param items the verdict of each graded item
 * @param pendingReason why a submitted SQL attempt is awaiting Sandbox, null otherwise
 */
@SuppressWarnings({"PMD.UnusedAssignment", "PMD.CommentSize"})
public record InlineResultResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("status") String status,
        @JsonProperty("quality") BigDecimal quality,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("items") List<InlineItemResult> items,
        @JsonProperty("pending_reason") String pendingReason) {

    /** Keeps the original result constructor for callers without a pending reason. */
    public InlineResultResponse(String initialAttemptId, String initialStatus, BigDecimal initialQuality,
            Instant initialSubmittedAt, List<InlineItemResult> initialItems) {
        this(initialAttemptId, initialStatus, initialQuality, initialSubmittedAt, initialItems, null);
    }

    /**
     * Creates the result with an immutable copy of its items.
     * @param attemptId the attempt id
     * @param status the status
     * @param quality the quality
     * @param submittedAt the freeze instant
     * @param items the item verdicts
     */
    public InlineResultResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /**
     * Verdict of one graded item.
     * @param itemId {@code bugs}, a blank id or, for SQL, a dataset id
     * @param correct whether the item was answered correctly
     * @param feedback what the student is told about the item; only SQL challenges have it
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @SuppressWarnings("PMD.CommentSize")
    public record InlineItemResult(
            @JsonProperty("item_id") String itemId,
            @JsonProperty("correct") boolean correct,
            @JsonProperty("feedback") SqlDatasetFeedback feedback) {

        /**
         * Creates the verdict of an item that has no feedback.
         * @param initialItemId the item id
         * @param isCorrect whether the item was answered correctly
         */
        public InlineItemResult(String initialItemId, boolean isCorrect) {
            this(initialItemId, isCorrect, null);
        }
    }
}

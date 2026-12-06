package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeCommentRevision;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the code reviews and their comments. Drafts are unique per attempt and reviewer
 * through a partial index, and published rows are sealed by the triggers of V58.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AttemptCodeReviewRepository {

    /** Opening of every review query. */
    private static final String SELECT = "SELECT ";

    /** Column name for comment identifier. */
    private static final String COL_COMMENT_ID = "comment_id";

    /** Column name for creation timestamp. */
    private static final String COL_CREATED_AT = "created_at";

    /** Columns of a review, read by {@link #toReview}. */
    private static final String REVIEW_COLUMNS = """
            review_id, attempt_id, submission_sha, reviewer_id, state, summary, created_at, updated_at, published_at
            """;

    /** The same columns qualified with the review alias, for joins. */
    private static final String QUALIFIED_REVIEW_COLUMNS = """
            r.review_id, r.attempt_id, r.submission_sha, r.reviewer_id, r.state, r.summary, r.created_at,
            r.updated_at, r.published_at
            """;

    /** Columns of a comment, read by {@link #toComment}. */
    private static final String COMMENT_COLUMNS = """
            comment_id, review_id, path, start_line, end_line, body, suggestion, created_at, updated_at
            """;

    /** Columns of a comment revision, read by {@link #toCommentRevision}. */
    private static final String REVISION_COLUMNS = """
            revision_id, comment_id, revision, action, start_line, end_line, body, suggestion, editor_id, created_at
            """;

    /** Columns of a summary, read by {@link #toSummary}. */
    private static final String SUMMARY_COLUMNS = """
            summary_id, attempt_id, author_id, title, body, version, created_at, updated_at, deleted_at, deleted_by
            """;

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the repository.
     * @param reviewJdbcTemplate shared datasource JDBC operations
     */
    public AttemptCodeReviewRepository(JdbcTemplate reviewJdbcTemplate) {
        this.jdbcTemplate = reviewJdbcTemplate;
    }

    /**
     * Opens a draft unless the reviewer already has one for the attempt. Two racing first comments
     * both succeed and converge on the single draft that the partial index keeps.
     * @param reviewId the identifier used if the draft is created
     * @param attemptId the attempt
     * @param submissionSha the frozen submission
     * @param reviewerId the professor
     * @param at the instant
     */
    public void insertDraftIfAbsent(UUID reviewId, String attemptId, String submissionSha, String reviewerId,
            Instant at) {
        jdbcTemplate.update("""
                INSERT INTO attempt_code_reviews (review_id, attempt_id, submission_sha, reviewer_id, state,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, 'DRAFT', ?, ?)
                ON CONFLICT (attempt_id, reviewer_id) WHERE state = 'DRAFT' DO NOTHING
                """, reviewId, attemptId, submissionSha, reviewerId, Timestamp.from(at), Timestamp.from(at));
    }

    /**
     * Reads the draft of one reviewer.
     * @param attemptId the attempt
     * @param reviewerId the professor
     * @return the draft, or empty
     */
    public Optional<CodeReview> findDraft(String attemptId, String reviewerId) {
        return jdbcTemplate.query(SELECT + REVIEW_COLUMNS + " FROM attempt_code_reviews"
                + " WHERE attempt_id = ? AND reviewer_id = ? AND state = 'DRAFT'",
                (resultSet, rowNumber) -> toReview(resultSet), attemptId, reviewerId).stream().findFirst();
    }

    /**
     * Takes the transaction-scoped lock of one reviewer on one attempt, so that concurrent
     * publications of the same reviewer run one after another and each reads what the previous one
     * committed.
     * @param attemptId the attempt
     * @param reviewerId the professor
     */
    public void lockReviewer(String attemptId, String reviewerId) {
        jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                "attempt-code-review:" + attemptId + ":" + reviewerId);
    }

    /**
     * Reads the newest round one reviewer published on an attempt.
     * @param attemptId the attempt
     * @param reviewerId the professor
     * @return the identifier of that round, or empty when the reviewer published none
     */
    public Optional<UUID> findLatestPublishedId(String attemptId, String reviewerId) {
        return jdbcTemplate.query("SELECT review_id FROM attempt_code_reviews"
                + " WHERE attempt_id = ? AND reviewer_id = ? AND state = 'PUBLISHED'"
                + " ORDER BY published_at DESC, review_id LIMIT 1",
                (resultSet, rowNumber) -> resultSet.getObject("review_id", UUID.class), attemptId, reviewerId)
                .stream().findFirst();
    }

    /**
     * Reads one review of an attempt, whoever wrote it and in whatever state it is.
     * @param attemptId the attempt
     * @param reviewId the review
     * @return the review, or empty when it is not in this attempt
     */
    public Optional<CodeReview> findInAttempt(String attemptId, UUID reviewId) {
        return jdbcTemplate.query(SELECT + REVIEW_COLUMNS + " FROM attempt_code_reviews"
                + " WHERE attempt_id = ? AND review_id = ?",
                (resultSet, rowNumber) -> toReview(resultSet), attemptId, reviewId).stream().findFirst();
    }

    /**
     * Reads the review that owns a comment of an attempt.
     * @param attemptId the attempt
     * @param commentId the comment
     * @return the owning review, or empty when the comment is not in this attempt
     */
    public Optional<CodeReview> findReviewOfComment(String attemptId, UUID commentId) {
        return jdbcTemplate.query(SELECT + QUALIFIED_REVIEW_COLUMNS + " FROM attempt_code_comments c"
                + " JOIN attempt_code_reviews r ON r.review_id = c.review_id"
                + " WHERE r.attempt_id = ? AND c.comment_id = ?",
                (resultSet, rowNumber) -> toReview(resultSet), attemptId, commentId).stream().findFirst();
    }

    /**
     * Reads one comment of an attempt, whoever wrote it.
     * @param attemptId the attempt
     * @param commentId the comment
     * @return the comment, or empty when it is not in this attempt
     */
    public Optional<CodeComment> findCommentInAttempt(String attemptId, UUID commentId) {
        return jdbcTemplate.query("SELECT c.comment_id, c.review_id, c.path, c.start_line, c.end_line, c.body,"
                + " c.suggestion, c.created_at, c.updated_at FROM attempt_code_comments c"
                + " JOIN attempt_code_reviews r ON r.review_id = c.review_id"
                + " WHERE r.attempt_id = ? AND c.comment_id = ?",
                (resultSet, rowNumber) -> toComment(resultSet), attemptId, commentId).stream().findFirst();
    }

    /**
     * Reads the published reviews of an attempt, newest first.
     * @param attemptId the attempt
     * @return the reviews
     */
    public List<CodeReview> findPublished(String attemptId) {
        return jdbcTemplate.query(SELECT + REVIEW_COLUMNS + " FROM attempt_code_reviews"
                + " WHERE attempt_id = ? AND state = 'PUBLISHED' ORDER BY published_at DESC, review_id",
                (resultSet, rowNumber) -> toReview(resultSet), attemptId);
    }

    /**
     * Reads the comments of one review in reading order.
     * @param reviewId the review
     * @return the comments
     */
    public List<CodeComment> findComments(UUID reviewId) {
        return jdbcTemplate.query(SELECT + COMMENT_COLUMNS + " FROM attempt_code_comments"
                + " WHERE review_id = ? ORDER BY path, start_line, end_line, created_at, comment_id",
                (resultSet, rowNumber) -> toComment(resultSet), reviewId);
    }

    /**
     * Inserts one comment into a draft.
     * @param comment the comment
     */
    public void insertComment(CodeComment comment) {
        jdbcTemplate.update("""
                INSERT INTO attempt_code_comments (comment_id, review_id, path, start_line, end_line, body,
                    suggestion, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, comment.commentId(), comment.reviewId(), comment.path(), comment.startLine(),
                comment.endLine(), comment.body(), comment.suggestion(), Timestamp.from(comment.createdAt()),
                Timestamp.from(comment.updatedAt()));
    }

    /**
     * Rewrites the editable fields of a draft comment.
     * @param commentId the comment
     * @param startLine the first line
     * @param endLine the last line
     * @param body the written comment
     * @param suggestion the replacement, or null
     * @param at the instant
     * @return whether a row was updated
     */
    public boolean updateComment(UUID commentId, int startLine, int endLine, String body, String suggestion,
            Instant at) {
        return jdbcTemplate.update("""
                UPDATE attempt_code_comments
                SET start_line = ?, end_line = ?, body = ?, suggestion = ?, updated_at = ?
                WHERE comment_id = ?
                """, startLine, endLine, body, suggestion, Timestamp.from(at), commentId) == 1;
    }

    /**
     * Removes one draft comment.
     * @param commentId the comment
     * @return whether a row was removed
     */
    public boolean deleteComment(UUID commentId) {
        return jdbcTemplate.update("DELETE FROM attempt_code_comments WHERE comment_id = ?", commentId) == 1;
    }

    /**
     * Records the last change of a draft.
     * @param reviewId the review
     * @param at the instant
     */
    public void touch(UUID reviewId, Instant at) {
        jdbcTemplate.update("UPDATE attempt_code_reviews SET updated_at = ? WHERE review_id = ?",
                Timestamp.from(at), reviewId);
    }

    /**
     * Takes the transaction-scoped lock of one published comment, so concurrent edits or retracts
     * serialize and check the latest revision under the lock.
     * @param commentId the comment
     */
    public void lockComment(UUID commentId) {
        jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                "attempt-code-comment:" + commentId);
    }

    /**
     * Reads all append-only revisions of one published comment in ascending revision order.
     * @param commentId the comment
     * @return the revisions, oldest first
     */
    public List<CodeCommentRevision> findRevisionsForComment(UUID commentId) {
        return jdbcTemplate.query(SELECT + REVISION_COLUMNS + " FROM attempt_code_comment_revisions"
                + " WHERE comment_id = ? ORDER BY revision ASC",
                (resultSet, rowNumber) -> toCommentRevision(resultSet), commentId);
    }

    /**
     * Reads all append-only revisions of every comment belonging to a review, ordered by comment and revision.
     * @param reviewId the review
     * @return the revisions
     */
    public List<CodeCommentRevision> findRevisionsForReview(UUID reviewId) {
        return jdbcTemplate.query("SELECT rv.revision_id, rv.comment_id, rv.revision, rv.action, rv.start_line,"
                + " rv.end_line, rv.body, rv.suggestion, rv.editor_id, rv.created_at"
                + " FROM attempt_code_comment_revisions rv"
                + " JOIN attempt_code_comments c ON c.comment_id = rv.comment_id"
                + " WHERE c.review_id = ? ORDER BY rv.comment_id, rv.revision ASC",
                (resultSet, rowNumber) -> toCommentRevision(resultSet), reviewId);
    }

    /**
     * Tells whether any comment of a review has a post-publication revision.
     * @param reviewId the review
     * @return true when at least one edit or retraction exists
     */
    public boolean hasRevisions(UUID reviewId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT EXISTS (SELECT 1"
                + " FROM attempt_code_comment_revisions rv"
                + " JOIN attempt_code_comments c ON c.comment_id = rv.comment_id WHERE c.review_id = ?)",
                Boolean.class, reviewId));
    }

    /**
     * Appends one revision to a published comment.
     * @param revision the revision
     */
    public void insertCommentRevision(CodeCommentRevision revision) {
        jdbcTemplate.update("""
                INSERT INTO attempt_code_comment_revisions (revision_id, comment_id, revision, action,
                    start_line, end_line, body, suggestion, editor_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, revision.revisionId(), revision.commentId(), revision.revision(), revision.action().name(),
                revision.startLine(), revision.endLine(), revision.body(), revision.suggestion(),
                revision.editorId(), Timestamp.from(revision.createdAt()));
    }

    /**
     * Seals a draft as published, only while it is still a draft.
     * @param reviewId the review
     * @param summary the closing summary, or null
     * @param at the publication instant
     * @return whether this call published the draft
     */
    public boolean publish(UUID reviewId, String summary, Instant at) {
        return jdbcTemplate.update("""
                UPDATE attempt_code_reviews
                SET state = 'PUBLISHED', summary = ?, published_at = ?, updated_at = ?
                WHERE review_id = ? AND state = 'DRAFT'
                """, summary, Timestamp.from(at), Timestamp.from(at), reviewId) == 1;
    }

    /**
     * Writes the closing summary of a round that stays in draft, so the web publishes it.
     * @param reviewId the draft
     * @param summary the summary, or null
     * @param at moment of the change
     * @return true when a draft was updated
     */
    public boolean saveDraftSummary(UUID reviewId, String summary, Instant at) {
        return jdbcTemplate.update("""
                UPDATE attempt_code_reviews
                SET summary = ?, updated_at = ?
                WHERE review_id = ? AND state = 'DRAFT'
                """, summary, Timestamp.from(at), reviewId) == 1;
    }

    /**
     * Inserts a new summary and its ordered comment links.
     * @param summary the summary to store
     */
    public void insertSummary(CodeReviewSummary summary) {
        jdbcTemplate.update("""
                INSERT INTO attempt_code_review_summaries
                    (summary_id, attempt_id, author_id, title, body, version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, summary.summaryId(), summary.attemptId(), summary.authorId(), summary.title(), summary.body(),
                summary.version(), Timestamp.from(summary.createdAt()), Timestamp.from(summary.updatedAt()));
        insertSummaryComments(summary.summaryId(), summary.commentIds());
    }

    /**
     * Reads one live (non-deleted) summary of an attempt with its ordered comment identifiers.
     * @param attemptId the attempt
     * @param summaryId the summary
     * @return the summary, or empty when missing or logically deleted
     */
    public Optional<CodeReviewSummary> findLiveSummary(String attemptId, UUID summaryId) {
        Optional<CodeReviewSummary> found = jdbcTemplate.query(SELECT + SUMMARY_COLUMNS
                + " FROM attempt_code_review_summaries"
                + " WHERE attempt_id = ? AND summary_id = ? AND deleted_at IS NULL",
                (resultSet, rowNumber) -> toSummary(resultSet, List.of()), attemptId, summaryId)
                .stream().findFirst();
        if (found.isEmpty()) {
            return Optional.empty();
        }
        List<UUID> commentIds = jdbcTemplate.query(
                "SELECT comment_id FROM attempt_code_review_summary_comments"
                        + " WHERE summary_id = ? ORDER BY position ASC",
                (resultSet, rowNumber) -> resultSet.getObject(COL_COMMENT_ID, UUID.class), summaryId);
        CodeReviewSummary header = found.get();
        return Optional.of(new CodeReviewSummary(header.summaryId(), header.attemptId(), header.authorId(),
                header.title(), header.body(), header.version(), header.createdAt(), header.updatedAt(),
                header.deletedAt(), header.deletedBy(), commentIds));
    }

    /**
     * Reads all live (non-deleted) summaries of an attempt, oldest first, each with its ordered comment ids.
     * @param attemptId the attempt
     * @return the live summaries
     */
    public List<CodeReviewSummary> findLiveSummaries(String attemptId) {
        List<CodeReviewSummary> headers = jdbcTemplate.query(SELECT + SUMMARY_COLUMNS
                + " FROM attempt_code_review_summaries"
                + " WHERE attempt_id = ? AND deleted_at IS NULL"
                + " ORDER BY created_at ASC, summary_id ASC",
                (resultSet, rowNumber) -> toSummary(resultSet, List.of()), attemptId);
        if (headers.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<UUID>> commentsBySummary = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT sc.summary_id, sc.comment_id
                FROM attempt_code_review_summary_comments sc
                JOIN attempt_code_review_summaries s ON s.summary_id = sc.summary_id
                WHERE s.attempt_id = ? AND s.deleted_at IS NULL
                ORDER BY sc.summary_id ASC, sc.position ASC
                """, (resultSet) -> {
            UUID summaryId = resultSet.getObject("summary_id", UUID.class);
            UUID commentId = resultSet.getObject(COL_COMMENT_ID, UUID.class);
            commentsBySummary.computeIfAbsent(summaryId, ignored -> new ArrayList<>()).add(commentId);
        }, attemptId);
        return headers.stream()
                .map(header -> new CodeReviewSummary(header.summaryId(), header.attemptId(), header.authorId(),
                        header.title(), header.body(), header.version(), header.createdAt(), header.updatedAt(),
                        header.deletedAt(), header.deletedBy(),
                        commentsBySummary.getOrDefault(header.summaryId(), List.of())))
                .toList();
    }

    /**
     * Atomically updates a live summary's text and bumps its optimistic concurrency version when
     * {@code expectedVersion} matches.
     * @param summaryId the summary
     * @param attemptId the attempt
     * @param authorId the author
     * @param title the new title, or null
     * @param body the new body
     * @param expectedVersion expected current version
     * @param at the update instant
     * @return true when updated; false when missing, deleted, not owned by author, or version mismatch
     */
    public boolean updateSummary(UUID summaryId, String attemptId, String authorId, String title, String body,
            int expectedVersion, Instant at) {
        return jdbcTemplate.update("""
                UPDATE attempt_code_review_summaries
                SET title = ?, body = ?, version = version + 1, updated_at = ?
                WHERE summary_id = ? AND attempt_id = ? AND author_id = ?
                    AND deleted_at IS NULL AND version = ?
                """, title, body, Timestamp.from(at), summaryId, attemptId, authorId, expectedVersion) == 1;
    }

    /**
     * Replaces the ordered comment links of a live summary.
     * @param summaryId the summary
     * @param commentIds ordered comment identifiers
     */
    public void replaceSummaryComments(UUID summaryId, List<UUID> commentIds) {
        jdbcTemplate.update("DELETE FROM attempt_code_review_summary_comments WHERE summary_id = ?", summaryId);
        insertSummaryComments(summaryId, commentIds);
    }

    /**
     * Atomically marks a live summary as logically deleted when {@code expectedVersion} matches.
     * Rows in {@code attempt_code_review_summaries} and {@code attempt_code_review_summary_comments}
     * are preserved.
     * @param summaryId the summary
     * @param attemptId the attempt
     * @param authorId the author
     * @param expectedVersion expected current version
     * @param at the deletion instant
     * @return true when logically deleted; false when missing, already deleted, not owned, or version mismatch
     */
    public boolean softDeleteSummary(UUID summaryId, String attemptId, String authorId, int expectedVersion,
            Instant at) {
        Timestamp timestamp = Timestamp.from(at);
        return jdbcTemplate.update("""
                UPDATE attempt_code_review_summaries
                SET deleted_at = ?, deleted_by = ?, version = version + 1, updated_at = ?
                WHERE summary_id = ? AND attempt_id = ? AND author_id = ?
                    AND deleted_at IS NULL AND version = ?
                """, timestamp, authorId, timestamp, summaryId, attemptId, authorId, expectedVersion) == 1;
    }

    private void insertSummaryComments(UUID summaryId, List<UUID> commentIds) {
        for (int position = 0; position < commentIds.size(); position++) {
            jdbcTemplate.update("""
                    INSERT INTO attempt_code_review_summary_comments (summary_id, comment_id, position)
                    VALUES (?, ?, ?)
                    """, summaryId, commentIds.get(position), position);
        }
    }

    private CodeReview toReview(ResultSet resultSet) throws SQLException {
        return new CodeReview(
                resultSet.getObject("review_id", UUID.class),
                resultSet.getString("attempt_id"),
                resultSet.getString("submission_sha"),
                resultSet.getString("reviewer_id"),
                CodeReview.State.parse(resultSet.getString("state")),
                resultSet.getString("summary"),
                instant(resultSet, COL_CREATED_AT),
                instant(resultSet, "updated_at"),
                instant(resultSet, "published_at"));
    }

    private CodeComment toComment(ResultSet resultSet) throws SQLException {
        return new CodeComment(
                resultSet.getObject(COL_COMMENT_ID, UUID.class),
                resultSet.getObject("review_id", UUID.class),
                resultSet.getString("path"),
                resultSet.getInt("start_line"),
                resultSet.getInt("end_line"),
                resultSet.getString("body"),
                resultSet.getString("suggestion"),
                instant(resultSet, COL_CREATED_AT),
                instant(resultSet, "updated_at"));
    }

    private CodeCommentRevision toCommentRevision(ResultSet resultSet) throws SQLException {
        return new CodeCommentRevision(
                resultSet.getObject("revision_id", UUID.class),
                resultSet.getObject(COL_COMMENT_ID, UUID.class),
                resultSet.getInt("revision"),
                CodeCommentRevision.Action.parse(resultSet.getString("action")),
                resultSet.getObject("start_line", Integer.class),
                resultSet.getObject("end_line", Integer.class),
                resultSet.getString("body"),
                resultSet.getString("suggestion"),
                resultSet.getString("editor_id"),
                instant(resultSet, COL_CREATED_AT));
    }

    private Instant instant(ResultSet resultSet, String column) throws SQLException {
        Timestamp value = resultSet.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private CodeReviewSummary toSummary(ResultSet resultSet, List<UUID> commentIds) throws SQLException {
        return new CodeReviewSummary(
                resultSet.getObject("summary_id", UUID.class),
                resultSet.getString("attempt_id"),
                resultSet.getString("author_id"),
                resultSet.getString("title"),
                resultSet.getString("body"),
                resultSet.getInt("version"),
                instant(resultSet, COL_CREATED_AT),
                instant(resultSet, "updated_at"),
                instant(resultSet, "deleted_at"),
                resultSet.getString("deleted_by"),
                commentIds);
    }
}

package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeCommentRevision;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeCommentNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewSummaryNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Line comments a professor leaves on the submitted code, kept as one draft and published at once.
 *
 * <p>The caller is always the assigned professor already admitted by the controller. The submitted
 * files are read through {@link AttemptSubmissionQueryService}, which pins the frozen SHA, so every
 * comment points at the code the student delivered. A draft is private to its author; a published
 * review is sealed, and any further comment opens a new review round. Nothing here touches the grade.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptCodeReviewService {

    /** Persistence of the reviews and comments. */
    private final AttemptCodeReviewRepository reviews;

    /** Frozen submission reads, which also yield the SHA and the files a comment can point at. */
    private final AttemptSubmissionQueryService submissions;

    /** Time source for the audit instants. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param repository persistence of the reviews
     * @param submissionReads frozen submission reads
     * @param timeSource time source
     */
    public AttemptCodeReviewService(AttemptCodeReviewRepository repository,
            AttemptSubmissionQueryService submissionReads, Clock timeSource) {
        this.reviews = repository;
        this.submissions = submissionReads;
        this.clock = timeSource;
    }

    /**
     * Reads the published reviews of an attempt and the caller's own draft.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @return the published rounds, newest first, and the caller's draft if any
     */
    @Transactional(readOnly = true)
    public CodeReviewView view(String attemptId, String reviewerId) {
        Optional<ReviewThread> draft = reviews.findDraft(attemptId, reviewerId).map(this::thread);
        return new CodeReviewView(publishedThreads(attemptId, true), draft.orElse(null),
                reviews.findLiveSummaries(attemptId));
    }

    /**
     * Reads the published rounds of an attempt, newest first, each with its comments. Drafts and
     * retracted comments are never part of the answer, so this is the read the owning student is
     * allowed to make.
     * @param attemptId the attempt
     * @return the published rounds, newest first; empty when none has been published
     */
    @Transactional(readOnly = true)
    public List<ReviewThread> published(String attemptId) {
        return publishedThreads(attemptId, false);
    }

    /**
     * Reads live summaries of an attempt for the owning student, filtering out any comments that
     * have been retracted while preserving summaries whose remaining visible comments are empty.
     * @param attemptId the attempt
     * @return the live summaries with retracted comment references removed
     */
    @Transactional(readOnly = true)
    public List<CodeReviewSummary> publishedSummaries(String attemptId) {
        return filterSummariesForStudent(attemptId, publishedThreads(attemptId, false));
    }

    /**
     * Reads published rounds only, without querying or exposing any teacher draft or retracted
     * comments.
     * @param attemptId the attempt
     * @return published rounds
     */
    @Transactional(readOnly = true)
    public CodeReviewView publishedView(String attemptId) {
        List<ReviewThread> threads = publishedThreads(attemptId, false);
        return new CodeReviewView(threads, null, filterSummariesForStudent(attemptId, threads));
    }

    /**
     * Adds a comment to the caller's draft, opening the draft with its first comment.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param command the comment
     * @return the stored comment
     */
    @Transactional
    public CodeComment addComment(String attemptId, String reviewerId, CreateCommand command) {
        return addComment(submissions.files(attemptId, reviewerId, false, false), reviewerId, command);
    }

    /**
     * Adds a comment from a public review session. Its token already authorized the teacher, so the
     * submission is read through the review path, which has no gateway organization headers.
     * @param attemptId the attempt
     * @param reviewerId the teacher of the review session
     * @param command the comment
     * @return the stored comment
     */
    @Transactional
    public CodeComment addCommentInReviewSession(String attemptId, String reviewerId, CreateCommand command) {
        return addComment(submissions.filesForReview(attemptId, reviewerId), reviewerId, command);
    }

    private CodeComment addComment(AttemptSubmissionQueryService.Files files, String reviewerId,
            CreateCommand command) {
        String attemptId = files.attemptId();
        String path = command.path();
        String body = checkedBody(files, command);

        Instant now = clock.instant();
        reviews.insertDraftIfAbsent(UUID.randomUUID(), attemptId, files.submittedSha(), reviewerId, now);
        CodeReview draft = reviews.findDraft(attemptId, reviewerId)
                .orElseThrow(() -> new CodeReviewConflictException("The draft could not be opened. Try again."));
        if (!draft.submissionSha().equals(files.submittedSha())) {
            throw new CodeReviewConflictException("The submission changed since the draft was started.");
        }
        CodeComment comment = new CodeComment(UUID.randomUUID(), draft.reviewId(), path,
                command.startLine(), command.endLine(), body, command.suggestion(), now, now);
        reviews.insertComment(comment);
        reviews.touch(draft.reviewId(), now);
        return comment;
    }

    /**
     * Rewrites the lines, body and replacement of a comment of the caller's draft. The path is fixed:
     * moving a comment to another file means deleting it and writing a new one.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param commentId the comment
     * @param command the new values
     * @return the updated comment
     */
    @Transactional
    public CodeComment editComment(String attemptId, String reviewerId, UUID commentId, EditCommand command) {
        return editComment(submissions.files(attemptId, reviewerId, false, false), reviewerId, commentId, command);
    }

    /**
     * Rewrites a comment from a public review session. Its token already authorized the teacher, so
     * the submission is read through the review path, which has no gateway organization headers.
     * @param attemptId the attempt
     * @param reviewerId the teacher of the review session
     * @param commentId the comment
     * @param command the new values
     * @return the updated comment
     */
    @Transactional
    public CodeComment editCommentInReviewSession(String attemptId, String reviewerId, UUID commentId,
            EditCommand command) {
        return editComment(submissions.filesForReview(attemptId, reviewerId), reviewerId, commentId, command);
    }

    private CodeComment editComment(AttemptSubmissionQueryService.Files files, String reviewerId, UUID commentId,
            EditCommand command) {
        String attemptId = files.attemptId();
        CodeComment current = ownDraftComment(attemptId, reviewerId, commentId);
        WorkspaceFile file = fileAt(files, current.path()).orElseThrow(() -> new CodeReviewConflictException(
                "The commented file is no longer part of the submission."));
        String body = strip(command.body());
        List<FieldIssue> issues = new ArrayList<>(CodeCommentRules.rangeIssues(command.startLine(), command.endLine(),
                CodeCommentRules.lineCount(file.content())));
        issues.addAll(CodeCommentRules.textIssues(body, command.suggestion()));
        CodeCommentRules.ensureValid(issues);

        Instant now = clock.instant();
        if (!reviews.updateComment(commentId, command.startLine(), command.endLine(), body, command.suggestion(), now)) {
            throw new CodeReviewConflictException("The comment changed. Reload it before trying again.");
        }
        reviews.touch(current.reviewId(), now);
        return new CodeComment(current.commentId(), current.reviewId(), current.path(), command.startLine(),
                command.endLine(), body, command.suggestion(), current.createdAt(), now);
    }

    /**
     * Removes a comment of the caller's draft.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param commentId the comment
     */
    @Transactional
    public void deleteComment(String attemptId, String reviewerId, UUID commentId) {
        CodeComment current = ownDraftComment(attemptId, reviewerId, commentId);
        if (!reviews.deleteComment(commentId)) {
            throw new CodeReviewConflictException("The comment changed. Reload it before trying again.");
        }
        reviews.touch(current.reviewId(), clock.instant());
    }

    /**
     * Saves the closing summary of the draft without publishing it: the web, with the teacher's
     * session, publishes the round. A code window never publishes on its own.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param summary the optional closing summary
     * @return the draft with its comments, possibly none
     */
    @Transactional
    public ReviewThread saveDraft(String attemptId, String reviewerId, String summary) {
        String text = summary == null || summary.isBlank() ? null : summary.strip();
        CodeCommentRules.ensureValid(CodeCommentRules.summaryIssues(text));
        Instant now = clock.instant();
        CodeReview draft = reviews.findDraft(attemptId, reviewerId)
                .orElseGet(() -> openDraft(attemptId, reviewerId, now));
        if (!reviews.saveDraftSummary(draft.reviewId(), text, now)) {
            throw new CodeReviewConflictException("The review was already published. Reload it before trying again.");
        }
        CodeReview saved = new CodeReview(draft.reviewId(), draft.attemptId(), draft.submissionSha(),
                draft.reviewerId(), CodeReview.State.DRAFT, text, draft.createdAt(), draft.publishedAt(), now);
        return new ReviewThread(saved, reviews.findComments(draft.reviewId()));
    }

    /**
     * Appends an edit revision to a published comment written by the caller, preserving the original
     * row for grading and regrade reproducibility.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param commentId the published comment
     * @param expectedRevision optimistic concurrency revision expected by the caller (0 when unrevised)
     * @param command the new line range, body and optional suggestion
     * @return the effective published comment after applying the edit
     */
    @Transactional
    public CodeComment editPublishedComment(String attemptId, String reviewerId, UUID commentId,
            Integer expectedRevision, EditCommand command) {
        CodeCommentRules.ensureValid(CodeCommentRules.expectedRevisionIssues(expectedRevision));
        CodeComment current = ownPublishedComment(attemptId, reviewerId, commentId);
        AttemptSubmissionQueryService.Files files = submissions.files(attemptId, reviewerId, false, false);
        WorkspaceFile file = fileAt(files, current.path()).orElseThrow(() -> new CodeReviewConflictException(
                "The commented file is no longer part of the submission."));
        String body = strip(command.body());
        List<FieldIssue> issues = new ArrayList<>(CodeCommentRules.rangeIssues(command.startLine(), command.endLine(),
                CodeCommentRules.lineCount(file.content())));
        issues.addAll(CodeCommentRules.textIssues(body, command.suggestion()));
        CodeCommentRules.ensureValid(issues);

        reviews.lockComment(commentId);
        CodeComment effective = applyRevisions(current, reviews.findRevisionsForComment(commentId));
        ensureEditableRevision(effective, expectedRevision);

        Instant now = clock.instant();
        CodeCommentRevision revision = new CodeCommentRevision(UUID.randomUUID(), commentId, expectedRevision + 1,
                CodeCommentRevision.Action.EDIT, command.startLine(), command.endLine(), body, command.suggestion(),
                reviewerId, now);
        reviews.insertCommentRevision(revision);
        return applyRevision(effective, revision);
    }

    /**
     * Logically retracts a published comment written by the caller by appending a RETRACT revision.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param commentId the published comment
     * @param expectedRevision optimistic concurrency revision expected by the caller (0 when unrevised)
     */
    @Transactional
    public void retractPublishedComment(String attemptId, String reviewerId, UUID commentId,
            Integer expectedRevision) {
        CodeCommentRules.ensureValid(CodeCommentRules.expectedRevisionIssues(expectedRevision));
        CodeComment current = ownPublishedComment(attemptId, reviewerId, commentId);
        reviews.lockComment(commentId);
        CodeComment effective = applyRevisions(current, reviews.findRevisionsForComment(commentId));
        ensureEditableRevision(effective, expectedRevision);

        Instant now = clock.instant();
        CodeCommentRevision revision = new CodeCommentRevision(UUID.randomUUID(), commentId, expectedRevision + 1,
                CodeCommentRevision.Action.RETRACT, null, null, null, null, reviewerId, now);
        reviews.insertCommentRevision(revision);
    }

    /**
     * Creates a summary grouping 1..50 published, non-retracted comments of the attempt in caller order.
     * Any assigned professor may group published comments from any reviewer on the same attempt.
     * @param attemptId the attempt
     * @param authorId the caller
     * @param command title, body and ordered comment ids
     * @return the created summary at version 1
     */
    @Transactional
    public CodeReviewSummary createSummary(String attemptId, String authorId, SummaryCommand command) {
        String title = normalizeTitle(command.title());
        String body = strip(command.body());
        List<FieldIssue> issues = new ArrayList<>(
                CodeCommentRules.summaryGroupIssues(title, body, command.commentIds()));
        if (issues.isEmpty()) {
            issues.addAll(validateSummaryCommentReferences(attemptId, command.commentIds()));
        }
        CodeCommentRules.ensureValid(issues);

        Instant now = clock.instant();
        CodeReviewSummary summary = new CodeReviewSummary(UUID.randomUUID(), attemptId, authorId, title, body,
                1, now, now, List.copyOf(command.commentIds()));
        reviews.insertSummary(summary);
        return summary;
    }

    /**
     * Updates a live summary written by the caller, guarded by optimistic concurrency {@code expectedVersion}.
     * Uses an atomic version-checked SQL UPDATE so concurrent stale updates fail with 409 without
     * altering comment links.
     * @param attemptId the attempt
     * @param authorId the caller
     * @param summaryId the summary
     * @param expectedVersion optimistic concurrency version expected by the caller
     * @param command new title, body and ordered comment ids
     * @return the updated summary with incremented version
     */
    @Transactional
    public CodeReviewSummary updateSummary(String attemptId, String authorId, UUID summaryId,
            Integer expectedVersion, SummaryCommand command) {
        CodeCommentRules.ensureValid(CodeCommentRules.expectedVersionIssues(expectedVersion));
        CodeReviewSummary current = ownLiveSummary(attemptId, authorId, summaryId);

        String title = normalizeTitle(command.title());
        String body = strip(command.body());
        List<FieldIssue> issues = new ArrayList<>(
                CodeCommentRules.summaryGroupIssues(title, body, command.commentIds()));
        if (issues.isEmpty()) {
            issues.addAll(validateSummaryCommentReferences(attemptId, command.commentIds()));
        }
        CodeCommentRules.ensureValid(issues);

        Instant now = clock.instant();
        if (!reviews.updateSummary(summaryId, attemptId, authorId, title, body, expectedVersion, now)) {
            ownLiveSummary(attemptId, authorId, summaryId);
            throw new CodeReviewConflictException("The summary changed. Reload it before trying again.");
        }
        List<UUID> orderedCommentIds = List.copyOf(command.commentIds());
        reviews.replaceSummaryComments(summaryId, orderedCommentIds);
        return new CodeReviewSummary(current.summaryId(), current.attemptId(), current.authorId(), title, body,
                expectedVersion + 1, current.createdAt(), now, orderedCommentIds);
    }

    /**
     * Logically deletes a live summary written by the caller, guarded by optimistic concurrency
     * {@code expectedVersion}. Rows in {@code attempt_code_review_summaries} and
     * {@code attempt_code_review_summary_comments} are preserved.
     * @param attemptId the attempt
     * @param authorId the caller
     * @param summaryId the summary
     * @param expectedVersion optimistic concurrency version expected by the caller
     */
    @Transactional
    public void deleteSummary(String attemptId, String authorId, UUID summaryId, Integer expectedVersion) {
        CodeCommentRules.ensureValid(CodeCommentRules.expectedVersionIssues(expectedVersion));
        ownLiveSummary(attemptId, authorId, summaryId);
        if (!reviews.softDeleteSummary(summaryId, attemptId, authorId, expectedVersion, clock.instant())) {
            ownLiveSummary(attemptId, authorId, summaryId);
            throw new CodeReviewConflictException("The summary changed. Reload it before trying again.");
        }
    }

    /**
     * Publishes the caller's draft atomically. Comments are optional: without a draft, a new round
     * is opened on the frozen submission and published at once, so a professor can publish only a
     * summary, or an empty round to attach a grade to.
     *
     * <p>Publications of the same reviewer on the same attempt are serialized by a transaction lock.
     * The newest published round is read before the lock and again under it: when another publication
     * committed in between, this one answers a conflict instead of publishing a second round.
     * @param attemptId the attempt
     * @param reviewerId the caller
     * @param summary the optional closing summary
     * @return the published review with its comments, possibly none
     */
    @Transactional
    public ReviewThread publish(String attemptId, String reviewerId, String summary) {
        String text = summary == null || summary.isBlank() ? null : summary.strip();
        CodeCommentRules.ensureValid(CodeCommentRules.summaryIssues(text));
        Optional<UUID> observed = reviews.findLatestPublishedId(attemptId, reviewerId);
        reviews.lockReviewer(attemptId, reviewerId);
        if (!observed.equals(reviews.findLatestPublishedId(attemptId, reviewerId))) {
            throw new CodeReviewConflictException("The review was already published. Reload it before trying again.");
        }
        Instant now = clock.instant();
        CodeReview draft = reviews.findDraft(attemptId, reviewerId).orElseGet(() -> openDraft(attemptId, reviewerId, now));
        if (!reviews.publish(draft.reviewId(), text, now)) {
            throw new CodeReviewConflictException("The review was already published. Reload it before trying again.");
        }
        CodeReview published = new CodeReview(draft.reviewId(), draft.attemptId(), draft.submissionSha(),
                draft.reviewerId(), CodeReview.State.PUBLISHED, text, draft.createdAt(), now, now);
        return new ReviewThread(published, reviews.findComments(draft.reviewId()));
    }

    private CodeReview openDraft(String attemptId, String reviewerId, Instant now) {
        // The public save-draft route has no tenant headers: the review read keeps the teaching
        // assignment check without the request-scoped organization guard.
        String submittedSha = submissions.metadataForReview(attemptId, reviewerId).submittedSha();
        if (submittedSha == null || submittedSha.isBlank()) {
            throw new RepositoryConflictException("The attempt has no frozen submission");
        }
        reviews.insertDraftIfAbsent(UUID.randomUUID(), attemptId, submittedSha, reviewerId, now);
        return reviews.findDraft(attemptId, reviewerId)
                .orElseThrow(() -> new CodeReviewConflictException("The draft could not be opened. Try again."));
    }

    private CodeComment ownDraftComment(String attemptId, String reviewerId, UUID commentId) {
        CodeReview owner = reviews.findReviewOfComment(attemptId, commentId)
                .filter(review -> review.reviewerId().equals(reviewerId))
                .orElseThrow(() -> new CodeCommentNotFoundException(commentId.toString()));
        if (owner.state() == CodeReview.State.PUBLISHED) {
            throw new CodeReviewConflictException("A published review cannot be changed.");
        }
        return reviews.findCommentInAttempt(attemptId, commentId)
                .orElseThrow(() -> new CodeCommentNotFoundException(commentId.toString()));
    }

    private CodeComment ownPublishedComment(String attemptId, String reviewerId, UUID commentId) {
        CodeReview owner = reviews.findReviewOfComment(attemptId, commentId)
                .filter(review -> review.reviewerId().equals(reviewerId))
                .orElseThrow(() -> new CodeCommentNotFoundException(commentId.toString()));
        if (owner.state() != CodeReview.State.PUBLISHED) {
            throw new CodeReviewConflictException("A draft comment must be changed through the draft endpoints.");
        }
        return reviews.findCommentInAttempt(attemptId, commentId)
                .orElseThrow(() -> new CodeCommentNotFoundException(commentId.toString()));
    }

    private static void ensureEditableRevision(CodeComment effective, int expectedRevision) {
        if (effective.revision() != expectedRevision) {
            throw new CodeReviewConflictException("The comment changed. Reload it before trying again.");
        }
        if (effective.isRetracted()) {
            throw new CodeReviewConflictException("The comment was retracted and can no longer be changed.");
        }
    }

    private List<ReviewThread> publishedThreads(String attemptId, boolean includeRetracted) {
        return reviews.findPublished(attemptId).stream()
                .map(review -> publishedThread(review, includeRetracted))
                .toList();
    }

    private ReviewThread publishedThread(CodeReview review, boolean includeRetracted) {
        List<CodeComment> originals = reviews.findComments(review.reviewId());
        if (originals.isEmpty()) {
            return new ReviewThread(review, List.of());
        }
        List<CodeCommentRevision> revisions = reviews.findRevisionsForReview(review.reviewId());
        if (revisions.isEmpty()) {
            return new ReviewThread(review, originals);
        }
        Map<UUID, List<CodeCommentRevision>> byComment = revisions.stream()
                .collect(Collectors.groupingBy(CodeCommentRevision::commentId));
        List<CodeComment> effective = originals.stream()
                .map(comment -> applyRevisions(comment, byComment.getOrDefault(comment.commentId(), List.of())))
                .filter(comment -> includeRetracted || !comment.isRetracted())
                .sorted(Comparator.comparing(CodeComment::path)
                        .thenComparingInt(CodeComment::startLine)
                        .thenComparingInt(CodeComment::endLine)
                        .thenComparing(CodeComment::createdAt)
                        .thenComparing(CodeComment::commentId))
                .toList();
        return new ReviewThread(review, effective);
    }

    private static CodeComment applyRevisions(CodeComment original, List<CodeCommentRevision> revisions) {
        CodeComment current = original;
        for (CodeCommentRevision revision : revisions) {
            current = applyRevision(current, revision);
        }
        return current;
    }

    private static CodeComment applyRevision(CodeComment current, CodeCommentRevision revision) {
        if (revision.action() == CodeCommentRevision.Action.EDIT) {
            return new CodeComment(current.commentId(), current.reviewId(), current.path(),
                    revision.startLine(), revision.endLine(), revision.body(), revision.suggestion(),
                    current.createdAt(), current.updatedAt(), revision.revision(), revision.createdAt(),
                    current.retractedAt());
        }
        return new CodeComment(current.commentId(), current.reviewId(), current.path(),
                current.startLine(), current.endLine(), current.body(), current.suggestion(),
                current.createdAt(), current.updatedAt(), revision.revision(), current.editedAt(),
                revision.createdAt());
    }

    private ReviewThread thread(CodeReview review) {
        return new ReviewThread(review, reviews.findComments(review.reviewId()));
    }

    private static Optional<WorkspaceFile> fileAt(AttemptSubmissionQueryService.Files files, String path) {
        if (path == null) {
            return Optional.empty();
        }
        return files.files().stream().filter(file -> path.equals(file.path())).findFirst();
    }

    /**
     * Reads and validates a new teacher observation outside the academic publication transaction.
     * @param attemptId the attempt
     * @param reviewerId the reviewer
     * @param criterionId supplied criterion identity
     * @param command the new observation
     * @return validated observation bound to the frozen commit
     */
    @Transactional(propagation = Propagation.NEVER)
    public PreparedFeedbackComment prepareFeedbackComment(String attemptId, String reviewerId, String criterionId,
                                                          CreateCommand command) {
        var files = submissions.files(attemptId, reviewerId, false, false);
        String body = checkedBody(files, command);
        return new PreparedFeedbackComment(files.submittedSha(), new GradingCodeComment(criterionId, command.path(),
                command.startLine(), command.endLine(), body));
    }

    private String checkedBody(AttemptSubmissionQueryService.Files files, CreateCommand command) {
        String path = command.path();
        Optional<WorkspaceFile> file = fileAt(files, path);
        List<FieldIssue> issues = new ArrayList<>(CodeCommentRules.pathIssues(path,
                path != null && submissions.isSafePath(path), file.isPresent()));
        int lines = file.map(found -> CodeCommentRules.lineCount(found.content()))
                .orElse(CodeCommentRules.UNKNOWN_LINE_COUNT);
        issues.addAll(CodeCommentRules.rangeIssues(command.startLine(), command.endLine(), lines));
        String body = strip(command.body());
        issues.addAll(CodeCommentRules.textIssues(body, command.suggestion()));
        CodeCommentRules.ensureValid(issues);
        return body;
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }

    private static String normalizeTitle(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private CodeReviewSummary ownLiveSummary(String attemptId, String authorId, UUID summaryId) {
        return reviews.findLiveSummary(attemptId, summaryId)
                .filter(summary -> summary.authorId().equals(authorId))
                .orElseThrow(() -> new CodeReviewSummaryNotFoundException(summaryId.toString()));
    }

    private List<FieldIssue> validateSummaryCommentReferences(String attemptId, List<UUID> commentIds) {
        for (UUID commentId : commentIds) {
            Optional<CodeReview> owner = reviews.findReviewOfComment(attemptId, commentId);
            if (owner.isEmpty()) {
                return List.of(invalidCommentIssue(commentId, "not_found"));
            }
            if (owner.get().state() != CodeReview.State.PUBLISHED) {
                return List.of(invalidCommentIssue(commentId, "not_published"));
            }
            boolean retracted = reviews.findRevisionsForComment(commentId).stream()
                    .anyMatch(revision -> revision.action() == CodeCommentRevision.Action.RETRACT);
            if (retracted) {
                return List.of(invalidCommentIssue(commentId, "retracted"));
            }
        }
        return List.of();
    }

    private static FieldIssue invalidCommentIssue(UUID commentId, String reason) {
        return new FieldIssue(CodeCommentRules.COMMENT_IDS, PracticalErrorCode.VALIDATION_INVALID_VALUE,
                Map.of("comment_id", commentId.toString(), "reason", reason));
    }

    private List<CodeReviewSummary> filterSummariesForStudent(String attemptId, List<ReviewThread> visibleThreads) {
        Set<UUID> visibleCommentIds = visibleThreads.stream()
                .flatMap(thread -> thread.comments().stream())
                .filter(comment -> !comment.isRetracted())
                .map(CodeComment::commentId)
                .collect(Collectors.toSet());
        return reviews.findLiveSummaries(attemptId).stream()
                .map(summary -> new CodeReviewSummary(summary.summaryId(), summary.attemptId(), summary.authorId(),
                        summary.title(), summary.body(), summary.version(), summary.createdAt(), summary.updatedAt(),
                        summary.commentIds().stream().filter(visibleCommentIds::contains).toList()))
                .toList();
    }

    /**
     * A review with its comments, as the professor reads it.
     *
     * @param review the review
     * @param comments the comments in reading order
     */
    public record ReviewThread(CodeReview review, List<CodeComment> comments) {
    }

    /**
     * What the professor sees of one attempt: the published rounds, the own draft if any, and live summaries.
     *
     * @param published the published reviews, newest first
     * @param draft the caller's draft, or null
     * @param summaries live summaries grouping published comments
     */
    public record CodeReviewView(List<ReviewThread> published, ReviewThread draft,
            List<CodeReviewSummary> summaries) {

        /**
         * Preserves the 2-arg view for callers without summaries.
         * @param publishedRounds the published reviews, newest first
         * @param draftRound the caller's draft, or null
         */
        public CodeReviewView(List<ReviewThread> publishedRounds, ReviewThread draftRound) {
            this(publishedRounds, draftRound, List.of());
        }
    }

    /**
     * Input for creating or updating a summary that groups published comments.
     *
     * @param title optional short title, up to 120 characters
     * @param body summary text, 1..5000 characters
     * @param commentIds ordered 1..50 published, non-retracted comment identifiers
     */
    public record SummaryCommand(String title, String body, List<UUID> commentIds) {
    }

    /**
     * A comment the professor submits.
     *
     * @param path the file, as it appears in the submission
     * @param startLine the first line, 1-based
     * @param endLine the last line, inclusive
     * @param body the written comment
     * @param suggestion the optional replacement; an empty text removes the range
     */
    public record CreateCommand(String path, Integer startLine, Integer endLine, String body, String suggestion) {
    }

    /**
     * The new values of a comment of the caller's draft.
     *
     * @param startLine the first line, 1-based
     * @param endLine the last line, inclusive
     * @param body the written comment
     * @param suggestion the optional replacement, or null to drop it
     */
    public record EditCommand(Integer startLine, Integer endLine, String body, String suggestion) {
    }

    /**
     * Validated source anchor; publication rechecks its commit against the retained inference.
     * @param submittedSha frozen commit the anchor belongs to
     * @param content validated observation
     */
    public record PreparedFeedbackComment(String submittedSha, GradingCodeComment content) {
    }
}

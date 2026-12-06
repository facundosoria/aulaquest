package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeCommentResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeReviewSummaryResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CreateCodeCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CreateCodeReviewSummaryRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.EditCodeCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.EditPublishedCodeCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.PublishCodeReviewRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.UpdateCodeReviewSummaryRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeReviewListResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeReviewResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.EditGradingFeedbackRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.AddGradingFeedbackCommentRequest;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.LlmGradingFeedbackService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Parameter;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Code review of a submitted attempt, written by an assigned professor as line comments.
 *
 * <p>The same policy that authorizes the review marks authorizes this review: only a professor
 * with an active teaching assignment in the attempt's cohort reads or writes it. A professor
 * only sees and edits their own draft; published rounds are visible to every assigned professor.
 * The review never changes the attempt score.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/code-reviews")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CodeReviewController {
    /** Permission required to read code review rounds. */
    private static final String CODE_REVIEW_READ = "practical-challenge.code-review.read";

    /** Permission required to modify code review rounds. */
    private static final String CODE_REVIEW_WRITE = "practical-challenge.code-review.write";

    /** Legacy role retained while permission enforcement is disabled. */
    private static final String PROFESSOR_ROLE = "PROFESSOR";


    /** Safe message of the conflict when the course is closed on publication. */
    private static final String CLOSED_COURSE_MESSAGE =
            "The course is closed, so the review can no longer be published.";

    /** Safe message of the conflict when the course is closed on published comment changes. */
    private static final String CLOSED_COURSE_PUBLISHED_COMMENT_MESSAGE =
            "The course is closed, so published comments can no longer be modified.";

    /** Safe message of the conflict when the course is closed on summary changes. */
    private static final String CLOSED_COURSE_SUMMARY_MESSAGE =
            "The course is closed, so code review summaries can no longer be modified.";

    /** Use case of the comments, drafts and publication. */
    private final AttemptCodeReviewService codeReviews;

    /** Attempts, to resolve the cohort of the access policy. */
    private final AttemptJpaRepository attempts;

    /** Shared authorization of the teacher-facing reads. */
    private final EvidenceAccessPolicy accessPolicy;

    /** Tells whether the course of the attempt is closed. */
    private final ClosedCourseGuard closedCourse;

    /** Stable automatic feedback and author-private teacher edits, separate from sealed PR236 rounds. */
    private final LlmGradingFeedbackService gradingFeedback;

    /**
     * Lists the published rounds of the attempt and the caller's own draft.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the rounds
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_READ, legacyRoles = {PROFESSOR_ROLE})
    @GetMapping
    public ResponseEntity<CodeReviewListResponse> view(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        var reviews = CodeReviewListResponse.from(codeReviews.view(attemptId, callerId));
        return ResponseEntity.ok(new CodeReviewListResponse(reviews.published(), reviews.draft(),
                new GradingFeedbackResponse.View(gradingFeedback.publishedForAttempt(attemptId)
                        .map(GradingFeedbackResponse::from).orElse(null), gradingFeedback.ownDraft(attemptId, callerId)
                        .map(GradingFeedbackResponse.Draft::from).orElse(null),
                        gradingFeedback.aiNotesForAttempt(attemptId).orElse(null)),
                reviews.summaries()));
    }

    /**
     * Published-only student view; private teacher drafts are never queried or serialized.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return published manual rounds plus the effective automatic feedback
     */
    @RequirePerson
    @GetMapping("/published")
    public ResponseEntity<CodeReviewListResponse> published(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        var attempt = attempts.findById(attemptId).orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        // This published-only owner view retains its legacy assigned-PROFESSOR exception in every mode.
        Set<String> roles = authorities(authentication);
        if (!AttemptOwnership.isOwner(attempt, callerId)
                && (!roles.contains("ROLE_PROFESSOR") || !accessPolicy.canReadEvidence(callerId, roles, attempt))) {
            throw new AssessmentAccessDeniedException();
        }
        var reviews = CodeReviewListResponse.from(codeReviews.publishedView(attemptId));
        return ResponseEntity.ok(new CodeReviewListResponse(reviews.published(), null,
                new GradingFeedbackResponse.View(gradingFeedback.publishedForAttempt(attemptId)
                        .map(GradingFeedbackResponse::from).orElse(null), null),
                reviews.summaries()));
    }

    /**
     * Opens a private copy of the currently published automatic feedback.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the private working copy of this caller
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/grading-feedback/draft")
    public ResponseEntity<GradingFeedbackResponse.Draft> openFeedbackDraft(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(GradingFeedbackResponse.Draft.from(gradingFeedback.openDraft(attemptId, callerId)));
    }

    /**
     * Saves only private textual edits; published feedback is unchanged until explicit publication.
     * @param attemptId the attempt
     * @param request the textual edits
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the updated private working copy
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PatchMapping("/grading-feedback/draft")
    public ResponseEntity<GradingFeedbackResponse.Draft> editFeedbackDraft(@PathVariable String attemptId,
            @RequestBody EditGradingFeedbackRequest request, @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(GradingFeedbackResponse.Draft.from(gradingFeedback.editDraft(attemptId, callerId,
                new LlmGradingFeedbackService.Edits(request.summary(), request.criterionFeedback(), request.commentBodies(),
                        request.removedComments()))));
    }

    /**
     * Adds an observation after the existing frozen-source reader validates its exact path and line range.
     * @param attemptId the attempt
     * @param request the new observation
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the updated private working copy
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/grading-feedback/draft/comments")
    public ResponseEntity<GradingFeedbackResponse.Draft> addFeedbackComment(@PathVariable String attemptId,
            @RequestBody AddGradingFeedbackCommentRequest request, @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        var prepared = codeReviews.prepareFeedbackComment(attemptId, callerId, request.criterionId(),
                new AttemptCodeReviewService.CreateCommand(request.path(), request.startLine(), request.endLine(), request.body(), null));
        return ResponseEntity.status(HttpStatus.CREATED).body(GradingFeedbackResponse.Draft.from(
                gradingFeedback.addDraftComment(attemptId, callerId, prepared)));
    }

    /**
     * Publishes edits into the same logical feedback and atomically restarts its retention boundary.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the effective published feedback
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/grading-feedback/draft/publish")
    public ResponseEntity<GradingFeedbackResponse> publishFeedbackDraft(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        return ResponseEntity.ok(GradingFeedbackResponse.from(gradingFeedback.publishDraft(attemptId, callerId)));
    }

    /**
     * Discards the private changes of this professor without removing anyone else's work.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return no content
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @DeleteMapping("/grading-feedback/draft")
    public ResponseEntity<Void> discardFeedbackDraft(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        gradingFeedback.discardDraft(attemptId, callerId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Adds a comment to the caller's draft, opening the draft with its first comment.
     * @param attemptId the attempt
     * @param request the comment
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the stored comment
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/draft/comments")
    public ResponseEntity<CodeCommentResponse> addComment(@PathVariable String attemptId,
            @RequestBody CreateCodeCommentRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        CodeComment comment = codeReviews.addComment(attemptId, callerId,
                new AttemptCodeReviewService.CreateCommand(request.path(), request.startLine(), request.endLine(),
                        request.body(), request.suggestion()));
        return ResponseEntity.status(HttpStatus.CREATED).body(CodeCommentResponse.from(comment));
    }

    /**
     * Rewrites a comment of the caller's draft.
     * @param attemptId the attempt
     * @param commentId the comment
     * @param request the new values
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the updated comment
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PatchMapping("/draft/comments/{commentId}")
    public ResponseEntity<CodeCommentResponse> editComment(@PathVariable String attemptId,
            @PathVariable UUID commentId, @RequestBody EditCodeCommentRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        CodeComment comment = codeReviews.editComment(attemptId, callerId, commentId,
                new AttemptCodeReviewService.EditCommand(request.startLine(), request.endLine(), request.body(),
                        request.suggestion()));
        return ResponseEntity.ok(CodeCommentResponse.from(comment));
    }

    /**
     * Removes a comment of the caller's draft.
     * @param attemptId the attempt
     * @param commentId the comment
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return no content
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @DeleteMapping("/draft/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(@PathVariable String attemptId, @PathVariable UUID commentId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        authorize(attemptId, callerId, authentication);
        codeReviews.deleteComment(attemptId, callerId, commentId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Publishes the caller's draft at once, sealing its comments.
     * @param attemptId the attempt
     * @param request the optional closing summary, may be absent
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the published round
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/draft/publish")
    public ResponseEntity<CodeReviewResponse> publish(@PathVariable String attemptId,
            @RequestBody(required = false) PublishCodeReviewRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication);
        if (closedCourse.isClosed(attempt.getCourseCohortId())) {
            throw new CodeReviewConflictException(CLOSED_COURSE_MESSAGE);
        }
        String summary = request == null ? null : request.summary();
        return ResponseEntity.ok(CodeReviewResponse.from(codeReviews.publish(attemptId, callerId, summary)));
    }

    /**
     * Appends an edit revision to a published comment written by the caller.
     * @param attemptId the attempt
     * @param commentId the published comment
     * @param request the new values and expected revision
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the effective published comment
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PatchMapping("/published/comments/{commentId}")
    public ResponseEntity<CodeCommentResponse> editPublishedComment(@PathVariable String attemptId,
            @PathVariable UUID commentId, @RequestBody EditPublishedCodeCommentRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication);
        if (closedCourse.isClosed(attempt.getCourseCohortId())) {
            throw new CodeReviewConflictException(CLOSED_COURSE_PUBLISHED_COMMENT_MESSAGE);
        }
        CodeComment comment = codeReviews.editPublishedComment(attemptId, callerId, commentId,
                request.expectedRevision(),
                new AttemptCodeReviewService.EditCommand(request.startLine(), request.endLine(), request.body(),
                        request.suggestion()));
        return ResponseEntity.ok(CodeCommentResponse.from(comment));
    }

    /**
     * Logically retracts a published comment written by the caller.
     * @param attemptId the attempt
     * @param commentId the published comment
     * @param expectedRevision optimistic concurrency revision expected by the caller
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return no content
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @DeleteMapping("/published/comments/{commentId}")
    public ResponseEntity<Void> retractPublishedComment(@PathVariable String attemptId,
            @PathVariable UUID commentId, @RequestParam("expected_revision") int expectedRevision,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication);
        if (closedCourse.isClosed(attempt.getCourseCohortId())) {
            throw new CodeReviewConflictException(CLOSED_COURSE_PUBLISHED_COMMENT_MESSAGE);
        }
        codeReviews.retractPublishedComment(attemptId, callerId, commentId, expectedRevision);
        return ResponseEntity.noContent().build();
    }

    /**
     * Creates a summary grouping published comments of the attempt.
     * @param attemptId the attempt
     * @param request title, body and ordered comment ids
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the created summary
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PostMapping("/summaries")
    public ResponseEntity<CodeReviewSummaryResponse> createSummary(@PathVariable String attemptId,
            @RequestBody CreateCodeReviewSummaryRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication);
        if (closedCourse.isClosed(attempt.getCourseCohortId())) {
            throw new CodeReviewConflictException(CLOSED_COURSE_SUMMARY_MESSAGE);
        }
        CodeReviewSummary summary = codeReviews.createSummary(attemptId, callerId,
                new AttemptCodeReviewService.SummaryCommand(request.title(), request.body(), request.commentIds()));
        return ResponseEntity.status(HttpStatus.CREATED).body(CodeReviewSummaryResponse.from(summary));
    }

    /**
     * Updates a live summary written by the caller, guarded by {@code expected_version}.
     * @param attemptId the attempt
     * @param summaryId the summary
     * @param request new title, body, ordered comment ids and expected version
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return the updated summary
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @PatchMapping("/summaries/{summaryId}")
    public ResponseEntity<CodeReviewSummaryResponse> updateSummary(@PathVariable String attemptId,
            @PathVariable UUID summaryId, @RequestBody UpdateCodeReviewSummaryRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication);
        if (closedCourse.isClosed(attempt.getCourseCohortId())) {
            throw new CodeReviewConflictException(CLOSED_COURSE_SUMMARY_MESSAGE);
        }
        CodeReviewSummary summary = codeReviews.updateSummary(attemptId, callerId, summaryId,
                request.expectedVersion(),
                new AttemptCodeReviewService.SummaryCommand(request.title(), request.body(), request.commentIds()));
        return ResponseEntity.ok(CodeReviewSummaryResponse.from(summary));
    }

    /**
     * Logically deletes a live summary written by the caller, guarded by {@code expected_version}.
     * @param attemptId the attempt
     * @param summaryId the summary
     * @param expectedVersion optimistic concurrency version expected by the caller
     * @param callerId the caller from the gateway
     * @param authentication the caller authorities
     * @return no content
     */
    @RequirePerson
    @RequirePermission(value = CODE_REVIEW_WRITE, legacyRoles = {PROFESSOR_ROLE})
    @DeleteMapping("/summaries/{summaryId}")
    public ResponseEntity<Void> deleteSummary(@PathVariable String attemptId,
            @PathVariable UUID summaryId, @RequestParam("expected_version") int expectedVersion,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @Parameter(hidden = true) Authentication authentication) {
        AttemptEntity attempt = authorize(attemptId, callerId, authentication);
        if (closedCourse.isClosed(attempt.getCourseCohortId())) {
            throw new CodeReviewConflictException(CLOSED_COURSE_SUMMARY_MESSAGE);
        }
        codeReviews.deleteSummary(attemptId, callerId, summaryId, expectedVersion);
        return ResponseEntity.noContent().build();
    }

    private AttemptEntity authorize(String attemptId, String callerId, Authentication authentication) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        if (!accessPolicy.canReadEvidence(callerId, authorities(authentication), attempt)) {
            throw new AssessmentAccessDeniedException();
        }
        return attempt;
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }
}

package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.CreateCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.EditCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewAuthoringStateResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentResponse;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionDiffQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Authoring of one review round from the desktop code window.
 *
 * <p>The round is the teacher's draft, or the latest round that teacher already published, so a
 * reopened window shows what was sent. The correction cases and the diff against the template come
 * from the same data the web review reads; a missing diff or correction never blocks the comments.</p>
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException",
        "PMD.ConsecutiveAppendsShouldReuse", "PMD.ConsecutiveLiteralAppends"})
public class ReviewAuthoringService {

    /** Longest diff the code window receives. */
    static final int MAX_TEMPLATE_DIFF_CHARS = 60_000;

    /** Rounds and comments of the attempt. */
    private final AttemptCodeReviewService reviews;

    /** Visible cases of the correction. */
    private final ReviewTestsService tests;

    /** Diff of the frozen submission against its base. */
    private final AttemptSubmissionDiffQueryService diffs;

    /**
     * Creates the service.
     * @param codeReviews rounds and comments
     * @param testsService correction cases
     * @param diffService submission diff
     */
    public ReviewAuthoringService(AttemptCodeReviewService codeReviews, ReviewTestsService testsService,
            AttemptSubmissionDiffQueryService diffService) {
        this.reviews = codeReviews;
        this.tests = testsService;
        this.diffs = diffService;
    }

    /**
     * Reads the current state of the review for a session.
     * @param session the review session
     * @return the draft or latest published round, the cases and the template diff
     */
    public ReviewAuthoringStateResponse state(ReviewSessionEntity session) {
        ReviewThread current = currentRound(session);
        return stateOf(session, current);
    }

    /**
     * Adds a line comment to the teacher's draft.
     * @param session the review session
     * @param request the comment
     * @return the stored comment
     */
    public ReviewCommentResponse addComment(ReviewSessionEntity session, ReviewCommentRequest request) {
        CodeComment comment = reviews.addCommentInReviewSession(session.getAttemptId(), session.getTeacherId(),
                new CreateCommand(request.path(), request.startLine(), request.endLine(), request.body(),
                        request.suggestion()));
        return ReviewCommentResponse.from(comment);
    }

    /**
     * Rewrites a line comment of the teacher's draft.
     * @param session the review session
     * @param commentId the comment
     * @param request the new values
     * @return the updated comment
     */
    public ReviewCommentResponse editComment(ReviewSessionEntity session, UUID commentId,
            ReviewCommentRequest request) {
        CodeComment comment = reviews.editCommentInReviewSession(session.getAttemptId(), session.getTeacherId(),
                commentId, new EditCommand(request.startLine(), request.endLine(), request.body(),
                        request.suggestion()));
        return ReviewCommentResponse.from(comment);
    }

    /**
     * Removes a line comment of the teacher's draft.
     * @param session the review session
     * @param commentId the comment
     */
    public void deleteComment(ReviewSessionEntity session, UUID commentId) {
        reviews.deleteComment(session.getAttemptId(), session.getTeacherId(), commentId);
    }

    /**
     * Saves the closing summary in the teacher's draft. It never publishes the round.
     * @param session the review session
     * @param summary the optional closing summary
     * @return the saved draft state
     */
    public ReviewAuthoringStateResponse saveDraft(ReviewSessionEntity session, String summary) {
        // The desktop only leaves the draft: a code window never publishes a round on its own, so a
        // leaked code (or its ticket) cannot put words in the teacher's mouth. The web publishes.
        ReviewThread draft = reviews.saveDraft(session.getAttemptId(), session.getTeacherId(), summary);
        return stateOf(session, draft);
    }

    private ReviewThread currentRound(ReviewSessionEntity session) {
        AttemptCodeReviewService.CodeReviewView view = reviews.view(session.getAttemptId(), session.getTeacherId());
        if (view.draft() != null) {
            return view.draft();
        }
        return view.published().stream()
                .filter(thread -> session.getTeacherId().equals(thread.review().reviewerId()))
                .findFirst()
                .orElse(null);
    }

    private ReviewAuthoringStateResponse stateOf(ReviewSessionEntity session, ReviewThread thread) {
        List<ReviewCommentResponse> comments = thread == null
                ? List.of()
                : thread.comments().stream().map(ReviewCommentResponse::from).toList();
        String summary = thread == null || thread.review().summary() == null ? "" : thread.review().summary();
        boolean published = thread != null && thread.review().state() == CodeReview.State.PUBLISHED;
        List<ReviewAuthoringStateResponse.ReviewTestCaseResponse> cases = tests.casesOf(session.getAttemptId())
                .stream()
                .map(ReviewAuthoringStateResponse.ReviewTestCaseResponse::from)
                .toList();
        TemplateDiff templateDiff = templateDiff(session.getAttemptId(), session.getTeacherId());
        return new ReviewAuthoringStateResponse(comments, summary, published,
                published ? thread.review().publishedAt() : null, cases, templateDiff.text(),
                templateDiff.truncated());
    }

    private TemplateDiff templateDiff(String attemptId, String teacherId) {
        try {
            AttemptSubmissionDiffQueryService.Diff diff = diffs.diffForReview(attemptId, teacherId);
            if (diff.files().isEmpty()) {
                return TemplateDiff.NONE;
            }
            StringBuilder text = new StringBuilder();
            boolean truncated = false;
            for (SubmissionFileChange file : diff.files()) {
                appendFile(text, file);
                if (text.length() >= MAX_TEMPLATE_DIFF_CHARS) {
                    truncated = true;
                    text = new StringBuilder(text.substring(0, MAX_TEMPLATE_DIFF_CHARS)).append("\n…\n");
                    break;
                }
            }
            return new TemplateDiff(text.toString(), truncated);
        } catch (RuntimeException unavailable) {
            log.debug("The template diff of attempt {} is not available ({})", attemptId,
                    unavailable.getClass().getSimpleName());
            return TemplateDiff.NONE;
        }
    }

    /**
     * Unified diff of the frozen submission against the template.
     * @param text bounded diff, or null when there is none
     * @param truncated whether the diff was cut before the end
     */
    private record TemplateDiff(String text, boolean truncated) {
        /** No diff at all. */
        static final TemplateDiff NONE = new TemplateDiff(null, false);
    }

    private static void appendFile(StringBuilder text, SubmissionFileChange file) {
        String previous = file.previousPath() == null ? file.path() : file.previousPath();
        text.append("--- a/").append(previous).append('\n');
        text.append("+++ b/").append(file.path()).append('\n');
        if (file.patch() != null) {
            text.append(file.patch());
            if (!file.patch().endsWith("\n")) {
                text.append('\n');
            }
        }
    }
}

package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.CodeReviewView;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionDiffQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The desktop sees its own draft or its latest round, plus tests and the template diff. */
class ReviewAuthoringServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String TEACHER = "professor-1";
    private static final String OTHER = "professor-2";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    private AttemptCodeReviewService reviews;
    private ReviewTestsService tests;
    private AttemptSubmissionDiffQueryService diffs;
    private ReviewAuthoringService service;
    private ReviewSessionEntity session;

    @BeforeEach
    void setUp() {
        reviews = mock(AttemptCodeReviewService.class);
        tests = mock(ReviewTestsService.class);
        diffs = mock(AttemptSubmissionDiffQueryService.class);
        service = new ReviewAuthoringService(reviews, tests, diffs);
        session = ReviewSessionEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT)
                .teacherId(TEACHER)
                .tokenExpiresAt(NOW.plusSeconds(3600))
                .build();
        when(tests.casesOf(ATTEMPT)).thenReturn(List.of());
    }

    @Test
    void readsTheDraftWithItsCommentsAndTheTemplateDiff() {
        UUID reviewId = UUID.randomUUID();
        CodeComment comment = comment(reviewId);
        when(reviews.view(ATTEMPT, TEACHER))
                .thenReturn(new CodeReviewView(List.of(), new ReviewThread(review(reviewId, CodeReview.State.DRAFT,
                        null, TEACHER), List.of(comment))));
        when(diffs.diffForReview(ATTEMPT, TEACHER)).thenReturn(new AttemptSubmissionDiffQueryService.Diff(
                ATTEMPT, "a".repeat(40), "b".repeat(40), false, List.of(new SubmissionFileChange(
                        "src/Main.java", null, SubmissionFileChangeStatus.MODIFIED, 1, 1,
                        "@@ -1 +1 @@\n-old\n+new\n"))));

        var state = service.state(session);

        assertThat(state.published()).isFalse();
        assertThat(state.summary()).isEmpty();
        assertThat(state.comments()).hasSize(1);
        assertThat(state.templateDiff()).contains("--- a/src/Main.java").contains("+new");
        assertThat(state.templateDiffTruncated()).isFalse();
    }

    @Test
    void saysWhenTheTemplateDiffWasCut() {
        when(reviews.view(ATTEMPT, TEACHER)).thenReturn(new CodeReviewView(List.of(), null));
        String hugePatch = "+" + "x".repeat(ReviewAuthoringService.MAX_TEMPLATE_DIFF_CHARS + 1000) + "\n";
        when(diffs.diffForReview(ATTEMPT, TEACHER)).thenReturn(new AttemptSubmissionDiffQueryService.Diff(
                ATTEMPT, "a".repeat(40), "b".repeat(40), false, List.of(new SubmissionFileChange(
                        "src/Main.java", null, SubmissionFileChangeStatus.MODIFIED, 1, 1, hugePatch))));

        var state = service.state(session);

        assertThat(state.templateDiffTruncated()).isTrue();
        assertThat(state.templateDiff()).hasSizeLessThan(ReviewAuthoringService.MAX_TEMPLATE_DIFF_CHARS + 10);
    }

    @Test
    void readsTheLatestRoundTheTeacherPublished() {
        UUID reviewId = UUID.randomUUID();
        when(reviews.view(ATTEMPT, TEACHER))
                .thenReturn(new CodeReviewView(List.of(
                        new ReviewThread(review(reviewId, CodeReview.State.PUBLISHED, "Looks good", TEACHER),
                                List.of(comment(reviewId))),
                        new ReviewThread(review(UUID.randomUUID(), CodeReview.State.PUBLISHED, "Other", OTHER),
                                List.of())),
                        null));

        var state = service.state(session);

        assertThat(state.published()).isTrue();
        assertThat(state.summary()).isEqualTo("Looks good");
        assertThat(state.publishedAt()).isEqualTo(NOW);
    }

    @Test
    void startsAnEmptyRoundWhenOnlyAColleaguePublished() {
        when(reviews.view(ATTEMPT, TEACHER)).thenReturn(new CodeReviewView(List.of(
                new ReviewThread(review(UUID.randomUUID(), CodeReview.State.PUBLISHED, "Other", OTHER),
                        List.of())), null));

        var state = service.state(session);

        assertThat(state.published()).isFalse();
        assertThat(state.comments()).isEmpty();
    }

    @Test
    void aMissingDiffOrCorrectionNeverBlocksTheRound() {
        when(reviews.view(ATTEMPT, TEACHER)).thenReturn(new CodeReviewView(List.of(), null));
        when(diffs.diffForReview(ATTEMPT, TEACHER))
                .thenThrow(new RepositoryConflictException("no repository"));

        var state = service.state(session);

        assertThat(state.templateDiff()).isNull();
        assertThat(state.tests()).isEmpty();
    }

    @Test
    void delegatesTheCommentOperationsToTheReviewService() {
        UUID reviewId = UUID.randomUUID();
        CodeComment comment = comment(reviewId);
        when(reviews.addCommentInReviewSession(any(), any(), any())).thenReturn(comment);
        when(reviews.editCommentInReviewSession(any(), any(), any(), any())).thenReturn(comment);

        var request = new ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentRequest(
                "src/Main.java", 1, 2, "Rename", null);

        assertThat(service.addComment(session, request).commentId()).isEqualTo(comment.commentId());
        assertThat(service.editComment(session, reviewId, request).commentId()).isEqualTo(comment.commentId());
        service.deleteComment(session, reviewId);

        verify(reviews).deleteComment(ATTEMPT, TEACHER, reviewId);
        // The public review route has no gateway organization headers: comments read the submission
        // through the review path.
        verify(reviews).addCommentInReviewSession(eq(ATTEMPT), eq(TEACHER), any());
        verify(reviews).editCommentInReviewSession(eq(ATTEMPT), eq(TEACHER), eq(reviewId), any());
    }

    @Test
    void sendingFromTheCodeWindowLeavesADraftForTheWeb() {
        UUID reviewId = UUID.randomUUID();
        when(reviews.saveDraft(ATTEMPT, TEACHER, "Done")).thenReturn(
                new ReviewThread(review(reviewId, CodeReview.State.DRAFT, "Done", TEACHER),
                        List.of(comment(reviewId))));

        var state = service.saveDraft(session, "Done");

        // A code window never publishes on its own: the teacher publishes the draft from the web.
        assertThat(state.published()).isFalse();
        assertThat(state.summary()).isEqualTo("Done");
        verify(reviews, never()).publish(any(), any(), any());
    }

    private static CodeReview review(UUID reviewId, CodeReview.State state, String summary, String reviewer) {
        return new CodeReview(reviewId, ATTEMPT, "b".repeat(40), reviewer, state, summary, NOW, NOW,
                state == CodeReview.State.PUBLISHED ? NOW : null);
    }

    private static CodeComment comment(UUID reviewId) {
        return new CodeComment(UUID.randomUUID(), reviewId, "src/Main.java", 1, 1, "Rename", null, NOW, NOW);
    }
}

package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.CreateCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.EditCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.SummaryCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeCommentRevision;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeCommentNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewSummaryNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Service rules of the code review: draft ownership, sealing after publication, the range and
 * text validation against the frozen submission, and the publication conflicts (CR-01 to CR-12).
 */
class AttemptCodeReviewServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String PROFESSOR = "professor-1";
    private static final String OTHER_PROFESSOR = "professor-2";
    private static final String SHA = "a".repeat(40);
    private static final String MAIN = "src/Main.java";
    private static final String CONTENT = "line one\nline two\nline three\n";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final int LONG_RANGE = 201;
    private static final int MAX_TEXT = 5000;

    private AttemptCodeReviewRepository reviews;
    private AttemptSubmissionQueryService submissions;
    private AttemptCodeReviewService service;

    @BeforeEach
    void setUp() throws Exception {
        reviews = mock(AttemptCodeReviewRepository.class);
        submissions = mock(AttemptSubmissionQueryService.class);
        service = new AttemptCodeReviewService(reviews, submissions,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(submissions.files(ATTEMPT, PROFESSOR, false, false)).thenReturn(submission());
        when(submissions.isSafePath(anyString())).thenReturn(true);
    }

    @Test
    void firstCommentOpensTheDraftAtTheFrozenShaAndStoresTheComment() {
        UUID draftId = UUID.randomUUID();
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.of(draft(draftId)));

        CodeComment comment = service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 1, 2, "  Rename this variable.  ", "int x = 1;"));

        verify(reviews).insertDraftIfAbsent(any(), eq(ATTEMPT), eq(SHA), eq(PROFESSOR), eq(NOW));
        verify(reviews).insertComment(comment);
        verify(reviews).touch(draftId, NOW);
        assertThat(comment.reviewId()).isEqualTo(draftId);
        assertThat(comment.body()).isEqualTo("Rename this variable.");
        assertThat(comment.suggestion()).isEqualTo("int x = 1;");
    }

    @Test
    void additionalGradingObservationUsesTheFrozenReaderAndChecksRealLinesWithoutWritingAReviewRound() {
        var prepared = service.prepareFeedbackComment(ATTEMPT, PROFESSOR, "code_quality",
                new CreateCommand(MAIN, 1, 2, "  Explain this responsibility.  ", null));
        assertThat(prepared.submittedSha()).isEqualTo(SHA);
        assertThat(prepared.content().body()).isEqualTo("Explain this responsibility.");
        assertThat(prepared.content().path()).isEqualTo(MAIN);
        assertThatThrownBy(() -> service.prepareFeedbackComment(ATTEMPT, PROFESSOR, "code_quality",
                new CreateCommand(MAIN, 4, 4, "Invalid anchor", null))).isInstanceOf(CodeReviewValidationException.class);
        org.mockito.Mockito.verifyNoInteractions(reviews);
    }

    @Test
    void anEmptySuggestionIsAcceptedAndMeansRemovingTheRange() {
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.of(draft(UUID.randomUUID())));

        CodeComment comment = service.addComment(ATTEMPT, PROFESSOR, new CreateCommand(MAIN, 3, 3, "Drop it.", ""));

        assertThat(comment.suggestion()).isEmpty();
    }

    @Test
    void aCommentIntoAnotherSubmissionShaIsRefused() {
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.of(draft(UUID.randomUUID(), "b".repeat(40))));

        assertThatThrownBy(() -> service.addComment(ATTEMPT, PROFESSOR, new CreateCommand(MAIN, 1, 1, "Text.", null)))
                .isInstanceOf(CodeReviewConflictException.class);
        verify(reviews, never()).insertComment(any());
    }

    @Test
    void aMissingFrozenSubmissionPropagatesBeforeAnyWrite() throws Exception {
        when(submissions.files(ATTEMPT, PROFESSOR, false, false))
                .thenThrow(new RepositoryConflictException("The attempt has no frozen submission"));

        assertThatThrownBy(() -> service.addComment(ATTEMPT, PROFESSOR, new CreateCommand(MAIN, 1, 1, "Text.", null)))
                .isInstanceOf(RepositoryConflictException.class);
        verify(reviews, never()).insertDraftIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void anUnsafeOrUnknownPathIsRejectedAsAnInvalidValue() {
        when(submissions.isSafePath("../secrets.env")).thenReturn(false);

        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand("../secrets.env", 1, 1, "Text.", null)))).containsExactly("path");
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand("src/Missing.java", 1, 1, "Text.", null)))).containsExactly("path");
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(null, 1, 1, "Text.", null)))).containsExactly("path");
        verify(reviews, never()).insertDraftIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void aLineOutsideTheFileOrAnInvertedRangeIsRejected() {
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 0, 1, "Text.", null)))).containsExactly("start_line");
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 1, 4, "Text.", null)))).containsExactly("end_line");
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 3, 2, "Text.", null)))).containsExactly("end_line");
    }

    @Test
    void aRangeOfMoreThanTwoHundredLinesIsRejectedAsTooLong() {
        String longFile = "x\n".repeat(LONG_RANGE);
        when(submissions.files(ATTEMPT, PROFESSOR, false, false)).thenReturn(
                new AttemptSubmissionQueryService.Files(ATTEMPT, SHA, List.of(new WorkspaceFile(MAIN, longFile))));

        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 1, LONG_RANGE, "Text.", null)))).containsExactly("end_line");
    }

    @Test
    void blankAndOversizedTextsAreRejectedWithEveryBrokenField() {
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "   ", null)))).containsExactly("body");
        assertThat(rejectedFields(() -> service.addComment(ATTEMPT, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "a".repeat(MAX_TEXT + 1), "b".repeat(MAX_TEXT + 1)))))
                .containsExactly("body", "suggestion");
    }

    @Test
    void theCallerEditsTheirOwnDraftCommentButKeepsThePath() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(draftOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));
        when(reviews.updateComment(eq(commentId), eq(2), eq(3), eq("Better."), isNull(), eq(NOW)))
                .thenReturn(true);

        CodeComment edited = service.editComment(ATTEMPT, PROFESSOR, commentId,
                new EditCommand(2, 3, "Better.", null));

        assertThat(edited.path()).isEqualTo(MAIN);
        assertThat(edited.startLine()).isEqualTo(2);
        assertThat(edited.suggestion()).isNull();
    }

    @Test
    void anotherTeachersDraftCommentLooksLikeAMissingOne() {
        UUID commentId = UUID.randomUUID();
        when(reviews.findReviewOfComment(ATTEMPT, commentId))
                .thenReturn(Optional.of(draftOf(comment(commentId, UUID.randomUUID()), OTHER_PROFESSOR)));

        assertThatThrownBy(() -> service.deleteComment(ATTEMPT, PROFESSOR, commentId))
                .isInstanceOf(CodeCommentNotFoundException.class);
        assertThatThrownBy(() -> service.editComment(ATTEMPT, PROFESSOR, commentId,
                new EditCommand(1, 1, "Text.", null))).isInstanceOf(CodeCommentNotFoundException.class);
        verify(reviews, never()).deleteComment(any());
    }

    @Test
    void aCommentOfAPublishedReviewCannotBeEditedOrDeleted() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(
                new CodeReview(stored.reviewId(), ATTEMPT, SHA, PROFESSOR, CodeReview.State.PUBLISHED,
                        null, NOW, NOW, NOW)));

        assertThatThrownBy(() -> service.deleteComment(ATTEMPT, PROFESSOR, commentId))
                .isInstanceOf(CodeReviewConflictException.class);
        assertThatThrownBy(() -> service.editComment(ATTEMPT, PROFESSOR, commentId,
                new EditCommand(1, 1, "Text.", null))).isInstanceOf(CodeReviewConflictException.class);
        verify(reviews, never()).deleteComment(any());
    }

    @Test
    void theCallerDeletesTheirOwnDraftComment() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(draftOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));
        when(reviews.deleteComment(commentId)).thenReturn(true);

        service.deleteComment(ATTEMPT, PROFESSOR, commentId);

        verify(reviews).deleteComment(commentId);
        verify(reviews).touch(stored.reviewId(), NOW);
    }

    @Test
    void aDraftWithoutCommentsIsPublished() {
        CodeReview draft = draft(UUID.randomUUID());
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.of(draft));
        when(reviews.publish(draft.reviewId(), null, NOW)).thenReturn(true);
        when(reviews.findComments(draft.reviewId())).thenReturn(List.of());

        AttemptCodeReviewService.ReviewThread published = service.publish(ATTEMPT, PROFESSOR, null);

        assertThat(published.review().state()).isEqualTo(CodeReview.State.PUBLISHED);
        assertThat(published.comments()).isEmpty();
    }

    @Test
    void withoutADraftARoundIsOpenedOnTheFrozenSubmissionAndPublished() {
        CodeReview opened = draft(UUID.randomUUID());
        when(submissions.metadataForReview(ATTEMPT, PROFESSOR)).thenReturn(
                new AttemptSubmissionResponse(ATTEMPT, "challenge", SHA, NOW, NOW, 0L, true, null));
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.empty(), Optional.of(opened));
        when(reviews.publish(opened.reviewId(), "Approved.", NOW)).thenReturn(true);
        when(reviews.findComments(opened.reviewId())).thenReturn(List.of());

        AttemptCodeReviewService.ReviewThread published = service.publish(ATTEMPT, PROFESSOR, "Approved.");

        verify(reviews).insertDraftIfAbsent(any(), eq(ATTEMPT), eq(SHA), eq(PROFESSOR), eq(NOW));
        assertThat(published.review().reviewId()).isEqualTo(opened.reviewId());
        assertThat(published.review().summary()).isEqualTo("Approved.");
        assertThat(published.comments()).isEmpty();
    }

    @Test
    void publishingSealsTheDraftWithTheSummaryAndTheClockInstant() {
        CodeReview draft = draft(UUID.randomUUID());
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.of(draft));
        when(reviews.publish(draft.reviewId(), "Good work overall.", NOW)).thenReturn(true);
        when(reviews.findComments(draft.reviewId())).thenReturn(List.of());

        AttemptCodeReviewService.ReviewThread published = service.publish(ATTEMPT, PROFESSOR, "  Good work overall.  ");

        assertThat(published.review().state()).isEqualTo(CodeReview.State.PUBLISHED);
        assertThat(published.review().publishedAt()).isEqualTo(NOW);
        assertThat(published.review().summary()).isEqualTo("Good work overall.");
    }

    @Test
    void aConcurrentPublicationIsAConflict() {
        CodeReview draft = draft(UUID.randomUUID());
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.of(draft));
        when(reviews.publish(any(), any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.publish(ATTEMPT, PROFESSOR, null))
                .isInstanceOf(CodeReviewConflictException.class);
    }

    @Test
    void withoutAFrozenSubmissionPublishingIsARepositoryConflictAndNothingIsInserted() {
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.empty());
        when(submissions.metadataForReview(ATTEMPT, PROFESSOR)).thenReturn(
                new AttemptSubmissionResponse(ATTEMPT, "challenge", null, NOW, null, null, true, null));

        assertThatThrownBy(() -> service.publish(ATTEMPT, PROFESSOR, "Approved."))
                .isInstanceOf(RepositoryConflictException.class);
        verify(reviews, never()).insertDraftIfAbsent(any(), any(), any(), any(), any());
        verify(reviews, never()).publish(any(), any(), any());
    }

    @Test
    void aRoundPublishedWhileWaitingForTheLockIsAConflict() {
        UUID committedMeanwhile = UUID.randomUUID();
        when(reviews.findLatestPublishedId(ATTEMPT, PROFESSOR))
                .thenReturn(Optional.empty(), Optional.of(committedMeanwhile));

        assertThatThrownBy(() -> service.publish(ATTEMPT, PROFESSOR, null))
                .isInstanceOf(CodeReviewConflictException.class);
        InOrder order = inOrder(reviews);
        order.verify(reviews).findLatestPublishedId(ATTEMPT, PROFESSOR);
        order.verify(reviews).lockReviewer(ATTEMPT, PROFESSOR);
        order.verify(reviews).findLatestPublishedId(ATTEMPT, PROFESSOR);
        verify(reviews, never()).findDraft(any(), any());
        verify(reviews, never()).insertDraftIfAbsent(any(), any(), any(), any(), any());
        verify(reviews, never()).publish(any(), any(), any());
    }

    @Test
    void anOversizedSummaryIsRejectedBeforeTheDraftIsRead() {
        assertThat(rejectedFields(() -> service.publish(ATTEMPT, PROFESSOR, "s".repeat(MAX_TEXT + 1))))
                .containsExactly("summary");
        verify(reviews, never()).findDraft(any(), any());
    }

    @Test
    void theViewShowsPublishedRoundsAndOnlyTheCallersOwnDraft() {
        CodeReview published = new CodeReview(UUID.randomUUID(), ATTEMPT, SHA, OTHER_PROFESSOR,
                CodeReview.State.PUBLISHED, null, NOW, NOW, NOW);
        when(reviews.findPublished(ATTEMPT)).thenReturn(List.of(published));
        when(reviews.findComments(published.reviewId())).thenReturn(List.of());
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.empty());

        AttemptCodeReviewService.CodeReviewView view = service.view(ATTEMPT, PROFESSOR);

        assertThat(view.published()).extracting(thread -> thread.review().reviewerId()).containsExactly(OTHER_PROFESSOR);
        assertThat(view.draft()).isNull();
    }

    @Test
    void publishedReadsOnlyThePublishedRoundsWithTheirCommentsAndNeverTheDraft() {
        UUID newest = UUID.randomUUID();
        UUID oldest = UUID.randomUUID();
        Instant later = NOW.plusSeconds(60);
        CodeReview newer = new CodeReview(newest, ATTEMPT, SHA, PROFESSOR, CodeReview.State.PUBLISHED, null,
                NOW, later, later);
        CodeReview older = new CodeReview(oldest, ATTEMPT, SHA, PROFESSOR, CodeReview.State.PUBLISHED, "First.",
                NOW, NOW, NOW);
        when(reviews.findPublished(ATTEMPT)).thenReturn(List.of(newer, older));
        when(reviews.findComments(newest)).thenReturn(List.of(comment(UUID.randomUUID(), newest)));
        when(reviews.findComments(oldest)).thenReturn(List.of());

        List<AttemptCodeReviewService.ReviewThread> rounds = service.published(ATTEMPT);

        assertThat(rounds).extracting(thread -> thread.review().reviewId()).containsExactly(newest, oldest);
        assertThat(rounds).allMatch(thread -> thread.review().state() == CodeReview.State.PUBLISHED);
        assertThat(rounds.get(0).comments()).hasSize(1);
        assertThat(rounds.get(1).comments()).isEmpty();
        verify(reviews, never()).findDraft(any(), any());
    }

    @Test
    void publishedIsEmptyWhenNothingWasPublished() {
        when(reviews.findPublished(ATTEMPT)).thenReturn(List.of());

        assertThat(service.published(ATTEMPT)).isEmpty();
        verify(reviews, never()).findComments(any());
    }

    @Test
    void theAuthorEditsTheirOwnPublishedCommentAtRevisionZero() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(publishedOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));
        when(reviews.findRevisionsForComment(commentId)).thenReturn(List.of());

        CodeComment edited = service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, 0,
                new EditCommand(2, 3, "  Updated body.  ", "int y = 2;"));

        verify(reviews).lockComment(commentId);
        verify(reviews).insertCommentRevision(any(CodeCommentRevision.class));
        assertThat(edited.path()).isEqualTo(MAIN);
        assertThat(edited.startLine()).isEqualTo(2);
        assertThat(edited.endLine()).isEqualTo(3);
        assertThat(edited.body()).isEqualTo("Updated body.");
        assertThat(edited.suggestion()).isEqualTo("int y = 2;");
        assertThat(edited.revision()).isEqualTo(1);
        assertThat(edited.editedAt()).isEqualTo(NOW);
        assertThat(edited.retractedAt()).isNull();
    }

    @Test
    void theAuthorRetractsTheirOwnPublishedComment() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(publishedOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));
        when(reviews.findRevisionsForComment(commentId)).thenReturn(List.of());

        service.retractPublishedComment(ATTEMPT, PROFESSOR, commentId, 0);

        verify(reviews).lockComment(commentId);
        verify(reviews).insertCommentRevision(org.mockito.ArgumentMatchers.argThat(rev ->
                rev.commentId().equals(commentId)
                        && rev.revision() == 1
                        && rev.action() == CodeCommentRevision.Action.RETRACT
                        && rev.startLine() == null
                        && rev.endLine() == null
                        && rev.body() == null
                        && rev.suggestion() == null
                        && rev.editorId().equals(PROFESSOR)
                        && rev.createdAt().equals(NOW)));
    }

    @Test
    void anotherTeachersPublishedCommentLooksLikeAMissingOne() {
        UUID commentId = UUID.randomUUID();
        when(reviews.findReviewOfComment(ATTEMPT, commentId))
                .thenReturn(Optional.of(publishedOf(comment(commentId, UUID.randomUUID()), OTHER_PROFESSOR)));

        assertThatThrownBy(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, 0,
                new EditCommand(1, 1, "Updated.", null))).isInstanceOf(CodeCommentNotFoundException.class);
        assertThatThrownBy(() -> service.retractPublishedComment(ATTEMPT, PROFESSOR, commentId, 0))
                .isInstanceOf(CodeCommentNotFoundException.class);
        verify(reviews, never()).insertCommentRevision(any());
    }

    @Test
    void aMismatchedExpectedRevisionIsAConflict() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(publishedOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));
        when(reviews.findRevisionsForComment(commentId)).thenReturn(List.of(
                new CodeCommentRevision(UUID.randomUUID(), commentId, 1, CodeCommentRevision.Action.EDIT,
                        2, 2, "First edit.", null, PROFESSOR, NOW)));

        assertThatThrownBy(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, 0,
                new EditCommand(1, 1, "Stale edit.", null)))
                .isInstanceOf(CodeReviewConflictException.class)
                .hasMessage("The comment changed. Reload it before trying again.");
        assertThatThrownBy(() -> service.retractPublishedComment(ATTEMPT, PROFESSOR, commentId, 0))
                .isInstanceOf(CodeReviewConflictException.class)
                .hasMessage("The comment changed. Reload it before trying again.");
        verify(reviews, never()).insertCommentRevision(any());
    }

    @Test
    void aRetractedPublishedCommentCannotBeEditedOrRetractedAgain() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(publishedOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));
        when(reviews.findRevisionsForComment(commentId)).thenReturn(List.of(
                new CodeCommentRevision(UUID.randomUUID(), commentId, 1, CodeCommentRevision.Action.RETRACT,
                        null, null, null, null, PROFESSOR, NOW)));

        assertThatThrownBy(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, 1,
                new EditCommand(1, 1, "Too late.", null)))
                .isInstanceOf(CodeReviewConflictException.class);
        assertThatThrownBy(() -> service.retractPublishedComment(ATTEMPT, PROFESSOR, commentId, 1))
                .isInstanceOf(CodeReviewConflictException.class);
        verify(reviews, never()).insertCommentRevision(any());
    }

    @Test
    void aDraftCommentCannotUsePublishedEditOrRetract() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(draftOf(stored, PROFESSOR)));

        assertThatThrownBy(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, 0,
                new EditCommand(1, 1, "Draft.", null)))
                .isInstanceOf(CodeReviewConflictException.class);
        assertThatThrownBy(() -> service.retractPublishedComment(ATTEMPT, PROFESSOR, commentId, 0))
                .isInstanceOf(CodeReviewConflictException.class);
        verify(reviews, never()).insertCommentRevision(any());
    }

    @Test
    void publishedEditValidatesLinesBodyAndExpectedRevision() {
        UUID commentId = UUID.randomUUID();
        CodeComment stored = comment(commentId, UUID.randomUUID());
        when(reviews.findReviewOfComment(ATTEMPT, commentId)).thenReturn(Optional.of(publishedOf(stored, PROFESSOR)));
        when(reviews.findCommentInAttempt(ATTEMPT, commentId)).thenReturn(Optional.of(stored));

        assertThat(rejectedFields(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, null,
                new EditCommand(1, 1, "Text.", null)))).containsExactly("expected_revision");
        assertThat(rejectedFields(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, -1,
                new EditCommand(1, 1, "Text.", null)))).containsExactly("expected_revision");
        assertThat(rejectedFields(() -> service.editPublishedComment(ATTEMPT, PROFESSOR, commentId, 0,
                new EditCommand(1, 4, "   ", null)))).containsExactly("end_line", "body");
        verify(reviews, never()).insertCommentRevision(any());
    }

    @Test
    void teacherViewKeepsRetractedCommentsFlaggedWhileStudentViewOmitsThem() {
        UUID reviewId = UUID.randomUUID();
        UUID editedId = UUID.randomUUID();
        UUID retractedId = UUID.randomUUID();
        Instant editInstant = NOW.plusSeconds(10);
        Instant retractInstant = NOW.plusSeconds(20);
        CodeReview published = new CodeReview(reviewId, ATTEMPT, SHA, PROFESSOR,
                CodeReview.State.PUBLISHED, null, NOW, NOW, NOW);
        when(reviews.findPublished(ATTEMPT)).thenReturn(List.of(published));
        when(reviews.findDraft(ATTEMPT, PROFESSOR)).thenReturn(Optional.empty());
        when(reviews.findComments(reviewId)).thenReturn(List.of(
                comment(editedId, reviewId),
                comment(retractedId, reviewId)));
        when(reviews.findRevisionsForReview(reviewId)).thenReturn(List.of(
                new CodeCommentRevision(UUID.randomUUID(), editedId, 1, CodeCommentRevision.Action.EDIT,
                        2, 3, "Edited.", "int z = 3;", PROFESSOR, editInstant),
                new CodeCommentRevision(UUID.randomUUID(), retractedId, 1, CodeCommentRevision.Action.RETRACT,
                        null, null, null, null, PROFESSOR, retractInstant)));

        AttemptCodeReviewService.CodeReviewView teacherView = service.view(ATTEMPT, PROFESSOR);
        assertThat(teacherView.published().get(0).comments()).hasSize(2);
        CodeComment teacherEdited = teacherView.published().get(0).comments().stream()
                .filter(c -> c.commentId().equals(editedId)).findFirst().orElseThrow();
        CodeComment teacherRetracted = teacherView.published().get(0).comments().stream()
                .filter(c -> c.commentId().equals(retractedId)).findFirst().orElseThrow();
        assertThat(teacherEdited.body()).isEqualTo("Edited.");
        assertThat(teacherEdited.revision()).isEqualTo(1);
        assertThat(teacherEdited.editedAt()).isEqualTo(editInstant);
        assertThat(teacherEdited.retractedAt()).isNull();
        assertThat(teacherRetracted.isRetracted()).isTrue();
        assertThat(teacherRetracted.retractedAt()).isEqualTo(retractInstant);
        assertThat(teacherRetracted.revision()).isEqualTo(1);

        List<AttemptCodeReviewService.ReviewThread> studentThreads = service.published(ATTEMPT);
        assertThat(studentThreads.get(0).comments()).hasSize(1);
        assertThat(studentThreads.get(0).comments().get(0).commentId()).isEqualTo(editedId);
        assertThat(studentThreads.get(0).comments().get(0).body()).isEqualTo("Edited.");

        AttemptCodeReviewService.CodeReviewView studentView = service.publishedView(ATTEMPT);
        assertThat(studentView.published().get(0).comments()).hasSize(1);
        assertThat(studentView.published().get(0).comments().get(0).commentId()).isEqualTo(editedId);
    }

    @Test
    void createSummaryGroupsPublishedCommentsFromAnyReviewerInCallerOrder() {
        UUID comment1 = UUID.randomUUID();
        UUID comment2 = UUID.randomUUID();
        UUID review1 = UUID.randomUUID();
        UUID review2 = UUID.randomUUID();
        when(reviews.findReviewOfComment(ATTEMPT, comment1)).thenReturn(Optional.of(
                new CodeReview(review1, ATTEMPT, SHA, PROFESSOR, CodeReview.State.PUBLISHED, null, NOW, NOW, NOW)));
        when(reviews.findReviewOfComment(ATTEMPT, comment2)).thenReturn(Optional.of(
                new CodeReview(review2, ATTEMPT, SHA, OTHER_PROFESSOR, CodeReview.State.PUBLISHED, null, NOW, NOW,
                        NOW)));

        CodeReviewSummary created = service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand("  General feedback  ", "  Focus on naming.  ", List.of(comment2, comment1)));

        assertThat(created.title()).isEqualTo("General feedback");
        assertThat(created.body()).isEqualTo("Focus on naming.");
        assertThat(created.version()).isEqualTo(1);
        assertThat(created.commentIds()).containsExactly(comment2, comment1);
        verify(reviews).insertSummary(created);
    }

    @Test
    void summaryValidationRejectsInvalidTitleBodyAndCommentReferences() {
        UUID validComment = UUID.randomUUID();
        UUID draftComment = UUID.randomUUID();
        UUID retractedComment = UUID.randomUUID();
        UUID foreignComment = UUID.randomUUID();
        when(reviews.findReviewOfComment(ATTEMPT, validComment)).thenReturn(Optional.of(
                publishedOf(comment(validComment, UUID.randomUUID()), PROFESSOR)));
        when(reviews.findReviewOfComment(ATTEMPT, draftComment)).thenReturn(Optional.of(
                draftOf(comment(draftComment, UUID.randomUUID()), PROFESSOR)));
        when(reviews.findReviewOfComment(ATTEMPT, retractedComment)).thenReturn(Optional.of(
                publishedOf(comment(retractedComment, UUID.randomUUID()), PROFESSOR)));
        when(reviews.findRevisionsForComment(retractedComment)).thenReturn(List.of(
                new CodeCommentRevision(UUID.randomUUID(), retractedComment, 1, CodeCommentRevision.Action.RETRACT,
                        null, null, null, null, PROFESSOR, NOW)));
        when(reviews.findReviewOfComment(ATTEMPT, foreignComment)).thenReturn(Optional.empty());

        assertThat(rejectedFields(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand("x".repeat(121), "   ", List.of()))))
                .containsExactlyInAnyOrder("title", "body", "comment_ids");
        assertThat(rejectedFields(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand(null, "Body.", List.of(validComment, validComment)))))
                .containsExactly("comment_ids");
        assertThat(rejectedFields(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand(null, "Body.", java.util.Arrays.asList(validComment, null)))))
                .containsExactly("comment_ids");
        assertThat(rejectedFields(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand(null, "Body.", java.util.Collections.nCopies(51, validComment)))))
                .containsExactly("comment_ids");
        assertThat(rejectedIssues(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand(null, "Body.", List.of(draftComment)))))
                .singleElement().satisfies(issue -> {
                    assertThat(issue.field()).isEqualTo("comment_ids");
                    assertThat(issue.code()).isEqualTo(
                            ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.VALIDATION_INVALID_VALUE);
                    assertThat(issue.params()).containsEntry("comment_id", draftComment.toString())
                            .containsEntry("reason", "not_published");
                });
        assertThat(rejectedIssues(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand(null, "Body.", List.of(retractedComment)))))
                .singleElement().satisfies(issue -> {
                    assertThat(issue.field()).isEqualTo("comment_ids");
                    assertThat(issue.code()).isEqualTo(
                            ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.VALIDATION_INVALID_VALUE);
                    assertThat(issue.params()).containsEntry("comment_id", retractedComment.toString())
                            .containsEntry("reason", "retracted");
                });
        assertThat(rejectedIssues(() -> service.createSummary(ATTEMPT, PROFESSOR,
                new SummaryCommand(null, "Body.", List.of(foreignComment)))))
                .singleElement().satisfies(issue -> {
                    assertThat(issue.field()).isEqualTo("comment_ids");
                    assertThat(issue.code()).isEqualTo(
                            ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.VALIDATION_INVALID_VALUE);
                    assertThat(issue.params()).containsEntry("comment_id", foreignComment.toString())
                            .containsEntry("reason", "not_found");
                });
    }

    @Test
    void summaryUpdateAndDeleteEnforceAuthorOwnershipLogicalDeleteAndVersionConcurrency() {
        UUID summaryId = UUID.randomUUID();
        UUID comment1 = UUID.randomUUID();
        UUID comment2 = UUID.randomUUID();
        CodeReviewSummary existing = new CodeReviewSummary(summaryId, ATTEMPT, PROFESSOR, "Title", "Body", 1, NOW, NOW,
                List.of(comment1));
        when(reviews.findLiveSummary(ATTEMPT, summaryId)).thenReturn(Optional.of(existing));
        when(reviews.findReviewOfComment(ATTEMPT, comment2)).thenReturn(Optional.of(
                publishedOf(comment(comment2, UUID.randomUUID()), PROFESSOR)));
        when(reviews.updateSummary(summaryId, ATTEMPT, PROFESSOR, "New", "Updated.", 1, NOW)).thenReturn(true);

        CodeReviewSummary updated = service.updateSummary(ATTEMPT, PROFESSOR, summaryId, 1,
                new SummaryCommand("New", "Updated.", List.of(comment2)));
        assertThat(updated.version()).isEqualTo(2);
        assertThat(updated.commentIds()).containsExactly(comment2);
        verify(reviews).replaceSummaryComments(summaryId, List.of(comment2));

        assertThatThrownBy(() -> service.updateSummary(ATTEMPT, OTHER_PROFESSOR, summaryId, 1,
                new SummaryCommand("New", "Updated.", List.of(comment2))))
                .isInstanceOf(CodeReviewSummaryNotFoundException.class);
        assertThatThrownBy(() -> service.deleteSummary(ATTEMPT, OTHER_PROFESSOR, summaryId, 1))
                .isInstanceOf(CodeReviewSummaryNotFoundException.class);

        when(reviews.updateSummary(summaryId, ATTEMPT, PROFESSOR, "New", "Stale.", 1, NOW)).thenReturn(false);
        assertThatThrownBy(() -> service.updateSummary(ATTEMPT, PROFESSOR, summaryId, 1,
                new SummaryCommand("New", "Stale.", List.of(comment2))))
                .isInstanceOf(CodeReviewConflictException.class);

        when(reviews.softDeleteSummary(summaryId, ATTEMPT, PROFESSOR, 1, NOW)).thenReturn(false);
        assertThatThrownBy(() -> service.deleteSummary(ATTEMPT, PROFESSOR, summaryId, 1))
                .isInstanceOf(CodeReviewConflictException.class);

        when(reviews.softDeleteSummary(summaryId, ATTEMPT, PROFESSOR, 2, NOW)).thenReturn(true);
        service.deleteSummary(ATTEMPT, PROFESSOR, summaryId, 2);
        verify(reviews).softDeleteSummary(summaryId, ATTEMPT, PROFESSOR, 2, NOW);

        when(reviews.findLiveSummary(ATTEMPT, summaryId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateSummary(ATTEMPT, PROFESSOR, summaryId, 2,
                new SummaryCommand("New", "Deleted.", List.of(comment2))))
                .isInstanceOf(CodeReviewSummaryNotFoundException.class);
        assertThatThrownBy(() -> service.deleteSummary(ATTEMPT, PROFESSOR, summaryId, 2))
                .isInstanceOf(CodeReviewSummaryNotFoundException.class);

        assertThat(rejectedFields(() -> service.updateSummary(ATTEMPT, PROFESSOR, summaryId, null,
                new SummaryCommand("New", "Body.", List.of(comment2)))))
                .containsExactly("expected_version");
        assertThat(rejectedFields(() -> service.updateSummary(ATTEMPT, PROFESSOR, summaryId, 0,
                new SummaryCommand("New", "Body.", List.of(comment2)))))
                .containsExactly("expected_version");
        assertThat(rejectedFields(() -> service.deleteSummary(ATTEMPT, PROFESSOR, summaryId, null)))
                .containsExactly("expected_version");
        assertThat(rejectedFields(() -> service.deleteSummary(ATTEMPT, PROFESSOR, summaryId, 0)))
                .containsExactly("expected_version");
    }

    @Test
    void commentRetractedAfterGroupingIsFilteredFromStudentSummariesWhileKeptInTeacherRead() {
        UUID reviewId = UUID.randomUUID();
        UUID keptId = UUID.randomUUID();
        UUID retractedId = UUID.randomUUID();
        UUID summaryPartialId = UUID.randomUUID();
        UUID summaryEmptyId = UUID.randomUUID();
        CodeReview published = new CodeReview(reviewId, ATTEMPT, SHA, PROFESSOR, CodeReview.State.PUBLISHED, null,
                NOW, NOW, NOW);
        CodeComment kept = comment(keptId, reviewId);
        CodeComment retracted = comment(retractedId, reviewId);
        CodeReviewSummary partial = new CodeReviewSummary(summaryPartialId, ATTEMPT, PROFESSOR, "Partial",
                "One visible, one retracted.", 1, NOW, NOW, List.of(retractedId, keptId));
        CodeReviewSummary allRetracted = new CodeReviewSummary(summaryEmptyId, ATTEMPT, PROFESSOR, "All retracted",
                "Still shown with text.", 1, NOW, NOW, List.of(retractedId));

        when(reviews.findPublished(ATTEMPT)).thenReturn(List.of(published));
        when(reviews.findComments(reviewId)).thenReturn(List.of(kept, retracted));
        when(reviews.findRevisionsForReview(reviewId)).thenReturn(List.of(
                new CodeCommentRevision(UUID.randomUUID(), retractedId, 1, CodeCommentRevision.Action.RETRACT,
                        null, null, null, null, PROFESSOR, NOW.plusSeconds(30))));
        when(reviews.findLiveSummaries(ATTEMPT)).thenReturn(List.of(partial, allRetracted));

        AttemptCodeReviewService.CodeReviewView teacherView = service.view(ATTEMPT, PROFESSOR);
        assertThat(teacherView.summaries()).hasSize(2);
        assertThat(teacherView.summaries().get(0).commentIds()).containsExactly(retractedId, keptId);
        assertThat(teacherView.summaries().get(1).commentIds()).containsExactly(retractedId);
        assertThat(teacherView.published().get(0).comments())
                .anySatisfy(c -> assertThat(c.commentId()).isEqualTo(retractedId).satisfies(
                        id -> assertThat(c.isRetracted()).isTrue()));

        AttemptCodeReviewService.CodeReviewView studentView = service.publishedView(ATTEMPT);
        assertThat(studentView.summaries()).hasSize(2);
        assertThat(studentView.summaries().get(0).commentIds()).containsExactly(keptId);
        assertThat(studentView.summaries().get(1).body()).isEqualTo("Still shown with text.");
        assertThat(studentView.summaries().get(1).commentIds()).isEmpty();

        List<CodeReviewSummary> mySummaries = service.publishedSummaries(ATTEMPT);
        assertThat(mySummaries).hasSize(2);
        assertThat(mySummaries.get(0).commentIds()).containsExactly(keptId);
        assertThat(mySummaries.get(1).body()).isEqualTo("Still shown with text.");
        assertThat(mySummaries.get(1).commentIds()).isEmpty();
    }

    private List<String> rejectedFields(ThrowingCallable call) {
        return rejectedIssues(call).stream().map(FieldIssue::field).toList();
    }

    private List<FieldIssue> rejectedIssues(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(CodeReviewValidationException.class);
        return ((CodeReviewValidationException) thrown).issues();
    }

    private static AttemptSubmissionQueryService.Files submission() {
        return new AttemptSubmissionQueryService.Files(ATTEMPT, SHA, List.of(new WorkspaceFile(MAIN, CONTENT)));
    }

    private static CodeReview draft(UUID reviewId) {
        return draft(reviewId, SHA);
    }

    private static CodeReview draft(UUID reviewId, String sha) {
        return new CodeReview(reviewId, ATTEMPT, sha, PROFESSOR, CodeReview.State.DRAFT, null, NOW, NOW, null);
    }

    private static CodeReview draftOf(CodeComment comment, String reviewer) {
        return new CodeReview(comment.reviewId(), ATTEMPT, SHA, reviewer, CodeReview.State.DRAFT, null, NOW, NOW, null);
    }

    private static CodeReview publishedOf(CodeComment comment, String reviewer) {
        return new CodeReview(comment.reviewId(), ATTEMPT, SHA, reviewer, CodeReview.State.PUBLISHED, null, NOW, NOW,
                NOW);
    }

    private static CodeComment comment(UUID commentId, UUID reviewId) {
        return new CodeComment(commentId, reviewId, MAIN, 1, 1, "Original.", null, NOW, NOW);
    }
}

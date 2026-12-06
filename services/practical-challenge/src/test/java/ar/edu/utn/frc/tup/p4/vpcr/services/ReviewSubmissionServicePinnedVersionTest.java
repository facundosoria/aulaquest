package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Proves submitReview reads the pinned immutable version instead of the legacy aggregate fallback. */
class ReviewSubmissionServicePinnedVersionTest {
    private final ReviewSubmissionJpaRepository submissions = mock(ReviewSubmissionJpaRepository.class);
    private final ReviewCommentJpaRepository comments = mock(ReviewCommentJpaRepository.class);
    private final AttemptFreezeService freezer = mock(AttemptFreezeService.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final ReviewChallengeJpaRepository challenges = mock(ReviewChallengeJpaRepository.class);
    private final ReviewContentVersionJpaRepository versions = mock(ReviewContentVersionJpaRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private ReviewSubmissionService service;
    private UUID pinnedVersionId;
    private String pinnedDiff;
    private String aggregateDiff;

    @BeforeEach
    void setUp() throws Exception {
        service = new ReviewSubmissionService(submissions, comments, freezer, attempts,
                new ReviewSubmissionContextSupport(attempts, challenges, versions), mapper,
                new AttemptReadAccessPolicy(mock(TeachingCourseAccessPolicy.class)));
        pinnedVersionId = UUID.randomUUID();
        pinnedDiff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\npinned\n"))));
        aggregateDiff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\naggregate\n"))));
        when(submissions.saveAndFlush(any(ReviewSubmissionEntity.class))).thenAnswer(
                invocation -> invocation.getArgument(0));
        when(comments.saveAll(any())).thenReturn(List.of());
    }

    @Test
    void storesThePinnedVersionSnapshotAndNumberInsteadOfTheAggregate() throws Exception {
        stubAttemptWithPin();
        when(versions.findByIdAndStatus(pinnedVersionId, "READY")).thenReturn(Optional.of(
                readyVersion(pinnedVersionId, 7, pinnedDiff)));

        ReviewSubmissionOutcome outcome = service.submitReview(validRequest(2), "student-1");

        assertEquals(false, outcome.replay());
        assertEquals(7, outcome.submission().getContentVersionNumber());
        assertEquals(pinnedDiff, outcome.submission().getContentSnapshot());
        verify(challenges, never()).findByChallengeId(any());
        verify(freezer).freezeInline("attempt-1", null, null);
    }

    @Test
    void rejectsAnAttemptPinnedToANonReadyVersion() {
        stubAttemptWithPin();
        when(versions.findByIdAndStatus(pinnedVersionId, "READY")).thenReturn(Optional.empty());

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.submitReview(validRequest(2), "student-1"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED, exception.getErrorCode());
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void rejectsAnAttemptWithoutAPinnedVersionWhenVersioningIsActive() {
        AttemptEntity attempt = stubAttempt();
        when(attempt.getVpcrContentVersionId()).thenReturn(null);

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.submitReview(validRequest(2), "student-1"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED, exception.getErrorCode());
        verify(challenges, never()).findByChallengeId(any());
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void thePinnedVersionRemainsTheSourceAfterTheAggregateChanges() throws Exception {
        stubAttemptWithPin();
        when(versions.findByIdAndStatus(pinnedVersionId, "READY")).thenReturn(Optional.of(
                readyVersion(pinnedVersionId, 7, pinnedDiff)));

        ReviewSubmissionOutcome outcome = service.submitReview(validRequest(2), "student-1");

        ReviewChallengeEntity editable = ReviewChallengeEntity.builder()
                .challengeId("challenge-1").title("Edited").description("Edited")
                .diff(aggregateDiff).versionNumber(8).status("READY").build();
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(editable));

        assertEquals(7, outcome.submission().getContentVersionNumber());
        assertEquals(pinnedDiff, outcome.submission().getContentSnapshot());
    }

    private void stubAttemptWithPin() {
        AttemptEntity attempt = stubAttempt();
        when(attempt.getVpcrContentVersionId()).thenReturn(pinnedVersionId);
    }

    private AttemptEntity stubAttempt() {
        AttemptEntity attempt = mock(AttemptEntity.class);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(attempt.getStudentId()).thenReturn("student-1");
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        when(attempt.getId()).thenReturn("attempt-1");
        when(challenge.getId()).thenReturn("challenge-1");
        when(challenge.getChallengeType()).thenReturn(type);
        when(type.getId()).thenReturn("java-virtual-code-review-v1");
        when(attempts.findByIdWithChallengeForUpdate("attempt-1")).thenReturn(Optional.of(attempt));
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.empty());
        return attempt;
    }

    private ReviewContentVersionEntity readyVersion(UUID id, int number, String diff) {
        ReviewChallengeEntity content = ReviewChallengeEntity.builder().id(UUID.randomUUID())
                .challengeId("challenge-1").title("Review").description("Statement")
                .diff(aggregateDiff).versionNumber(number).status("READY").build();
        return ReviewContentVersionEntity.builder().id(id).content(content).versionNumber(number)
                .status("READY").title("Review").statement("Statement").language("JAVA")
                .prNumber(1).prTitle("PR").prDescription("Description")
                .prAuthor("Author").prState("OPEN").prHeadBranch("feature").prBaseBranch("main")
                .diff(diff).build();
    }

    private ReviewSubmissionRequest validRequest(int endLine) {
        return ReviewSubmissionRequest.builder().attemptId("attempt-1").decision("APPROVE")
                .comments(List.of(ReviewCommentInput.builder().filePath("src/Main.java")
                        .targetType("FILE").startLine(1).endLine(endLine).side("NEW")
                        .severity("MAJOR").body("Fix this").build()))
                .build();
    }
}

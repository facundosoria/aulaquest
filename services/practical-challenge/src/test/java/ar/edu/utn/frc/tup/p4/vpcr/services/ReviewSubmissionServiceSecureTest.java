package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReviewSubmissionServiceSecureTest {
    private final ReviewSubmissionJpaRepository submissions = mock(ReviewSubmissionJpaRepository.class);
    private final ReviewCommentJpaRepository comments = mock(ReviewCommentJpaRepository.class);
    private final AttemptFreezeService freezer = mock(AttemptFreezeService.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final ReviewChallengeJpaRepository challenges = mock(ReviewChallengeJpaRepository.class);
    private final TeachingCourseAccessPolicy teachingAccess = mock(TeachingCourseAccessPolicy.class);
    private final OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private ReviewSubmissionService service;
    private AttemptEntity attempt;
    private PracticalChallengeEntity challenge;

    @BeforeEach
    void setUp() throws Exception {
        service = new ReviewSubmissionService(submissions, comments, freezer, attempts,
                new ReviewSubmissionContextSupport(attempts, challenges, null), mapper, attemptReadAccessPolicy());
        attempt = mock(AttemptEntity.class);
        challenge = mock(PracticalChallengeEntity.class);
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(attempt.getStudentId()).thenReturn("student-1");
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        when(challenge.getId()).thenReturn("challenge-1");
        when(challenge.getChallengeType()).thenReturn(type);
        when(type.getId()).thenReturn("java-virtual-code-review-v1");
        when(attempts.findByIdWithChallengeForUpdate("attempt-1")).thenReturn(Optional.of(attempt));
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.empty());
        when(submissions.saveAndFlush(any(ReviewSubmissionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(comments.saveAll(any())).thenReturn(List.of());
    }

    @Test
    void storesReadyVersionAndImmutableSnapshotAndFreezesAttempt() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1"))
                .thenReturn(Optional.of(ReviewChallengeEntity.builder().challengeId("challenge-1")
                        .status("READY").versionNumber(7).diff(diff).title("T").description("D").build()));
        ReviewSubmissionOutcome outcome = service.submitReview(validRequest(2), "student-1");
        ReviewSubmissionEntity saved = outcome.submission();
        assertFalse(outcome.replay());
        assertEquals("SUBMITTED", saved.getStatus());
        assertEquals(7, saved.getContentVersionNumber());
        assertEquals(diff, saved.getContentSnapshot());
        ReviewChallengeEntity editable = challenges.findByChallengeId("challenge-1").orElseThrow();
        editable.setDiff("[\"edited-after-submission\"]");
        editable.setVersionNumber(8);
        assertEquals(7, saved.getContentVersionNumber());
        assertEquals(diff, saved.getContentSnapshot());
        verify(freezer).freezeInline("attempt-1", null, null);
    }

    @Test
    void refusesAReviewOfAnAttemptTheMotorHasNotActivatedYet() {
        when(attempt.awaitsActivation()).thenReturn(true);

        assertThrows(AttemptNotActivatedException.class,
                () -> service.submitReview(validRequest(2), "student-1"));
        verify(freezer, never()).freezeInline(any(), any(), any());
        verify(submissions, never()).saveAndFlush(any());
    }

    @Test
    void persistsPrMessageWithNullFilePath() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\n", "changed\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = ReviewSubmissionRequest.builder().attemptId("attempt-1")
                .decision("COMMENT_ONLY").comments(List.of(ReviewCommentInput.builder()
                        .targetType("PR_MESSAGE").prPart("DESCRIPTION").severity("MINOR")
                        .body("Clarify the description").build())).build();
        org.mockito.Mockito.doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<ReviewCommentEntity> persisted = invocation.getArgument(0);
            assertNull(persisted.getFirst().getFilePath());
            return persisted;
        }).when(comments).saveAll(any());

        service.submitReview(request, "student-1");

        verify(comments).saveAll(any());
    }

    @Test
    void rejectsCommentRangeOutsideSnapshotOrMissingSide() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = validRequest(3);
        assertThrows(VpcrValidationException.class, () -> service.submitReview(request, "student-1"));
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void rejectsWrongStudentAndDraftContent() {
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("DRAFT").versionNumber(1).diff("[]").build()));
        VpcrValidationException wrongStudent = assertThrows(VpcrValidationException.class,
                () -> service.submitReview(validRequest(1), "student-2"));
        assertEquals(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                wrongStudent.getErrorCode());
        VpcrValidationException draft = assertThrows(VpcrValidationException.class,
                () -> service.submitReview(validRequest(1), "student-1"));
        assertEquals(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                draft.getErrorCode());
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void acceptsAnchorsOnOldAndNewSidesWhenLinesArePresentInHunks() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));

        service.submitReview(validRequest(1), "student-1");
        ReviewSubmissionRequest oldSide = validRequest(2);
        oldSide.getComments().get(0).setSide("OLD");
        oldSide.getComments().get(0).setStartLine(2);
        service.submitReview(oldSide, "student-1");
        assertEquals(2, oldSide.getComments().get(0).getStartLine());
    }

    @Test
    void rejectsRangeThatFallsInsideFileButOutsideAllDiffHunks() throws Exception {
        String original = String.join("\n", java.util.stream.IntStream.rangeClosed(1, 20)
                .mapToObj(i -> "line-" + i).toList());
        String modified = original.replace("line-20", "changed-20");
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", original, modified))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = validRequest(6);
        request.getComments().get(0).setStartLine(6);
        assertThrows(VpcrValidationException.class, () -> service.submitReview(request, "student-1"));
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void rejectsFileAnchorForFileNotPresentInDiff() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\n", "changed\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = validRequest(1);
        request.getComments().get(0).setFilePath("src/Other.java");
        assertThrows(VpcrValidationException.class, () -> service.submitReview(request, "student-1"));
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void repeatedIdenticalSubmissionReturnsTheStoredOneWithComments() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = validRequest(2);
        ReviewSubmissionEntity stored = ReviewSubmissionEntity.builder()
                .id(java.util.UUID.randomUUID()).attemptId("attempt-1").status("SUBMITTED")
                .decision("APPROVE").contentHash(serviceHash(request))
                .comments(List.of(ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity.builder()
                        .position(0).targetType("FILE").filePath("src/Main.java").startLine(1).endLine(2)
                        .side("NEW").severity("MAJOR").body("Fix this").build()))
                .build();
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.of(stored));

        ReviewSubmissionOutcome outcome = service.submitReview(request, "student-1");

        assertTrue(outcome.replay());
        assertEquals(stored, outcome.submission());
        assertEquals(1, outcome.submission().getComments().size());
        verify(submissions, never()).saveAndFlush(any());
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void duplicateWriteDoesNotQueryThroughTheRollbackOnlyTransaction() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        doThrow(new DataIntegrityViolationException("concurrent duplicate"))
                .when(submissions).saveAndFlush(any(ReviewSubmissionEntity.class));

        assertThrows(VpcrValidationException.class, () -> service.submitReview(validRequest(2), "student-1"));

        verify(submissions).saveAndFlush(any(ReviewSubmissionEntity.class));
        verify(submissions).findByAttemptIdWithComments("attempt-1");
        verifyNoInteractions(comments, freezer);
    }

    @Test
    void reportsEveryInvalidCommentWithItsIndex() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = ReviewSubmissionRequest.builder().attemptId("attempt-1")
                .decision("APPROVE").comments(List.of(
                        ReviewCommentInput.builder().filePath("src/Main.java").targetType("FILE")
                                .startLine(1).endLine(1).side("NEW").severity("MAJOR").body(" ").build(),
                        ReviewCommentInput.builder().filePath("src/Main.java").targetType("FILE")
                                .startLine(1).endLine(99).side("NEW").severity("MAJOR").body("Fix this").build()))
                .build();

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.submitReview(request, "student-1"));

        assertEquals(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_COMMENT_INVALID,
                exception.getErrorCode());
        assertEquals(List.of(0, 1), exception.getProblems().stream()
                .map(ReviewChallengeValidationProblem::index).toList());
        verify(submissions, never()).saveAndFlush(any());
    }

    @Test
    void replaySkipsValidationWhenTheStoredHashMatches() throws Exception {
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff(diff).build()));
        ReviewSubmissionRequest request = validRequest(99);
        ReviewSubmissionEntity stored = ReviewSubmissionEntity.builder()
                .id(java.util.UUID.randomUUID()).attemptId("attempt-1").status("SUBMITTED")
                .decision("APPROVE").contentHash(serviceHash(request)).build();
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.of(stored));

        ReviewSubmissionOutcome outcome = service.submitReview(request, "student-1");

        assertTrue(outcome.replay());
        verify(submissions, never()).saveAndFlush(any());
    }

    private String serviceHash(ReviewSubmissionRequest request) {
        var hash = new ReviewSubmissionHashSupport(
                new ReviewSubmissionCommentNormalizer("\n"));
        var normalized = ReviewSubmissionRequest.builder().attemptId(request.getAttemptId())
                .summary(request.getSummary()).decision(request.getDecision())
                .comments(request.getComments()).idempotencyKey(null).build();
        return hash.contentHash(normalized);
    }

    private ReviewSubmissionRequest validRequest(int endLine) {
        return ReviewSubmissionRequest.builder().attemptId("attempt-1").decision("APPROVE")
                .comments(List.of(ReviewCommentInput.builder().filePath("src/Main.java").targetType("FILE")
                        .startLine(1).endLine(endLine).side("NEW").severity("MAJOR").body("Fix this").build()))
                .build();
    }

    @Test
    void rejectsSubmissionAfterDeadline() {
        when(challenges.findByChallengeId("challenge-1")).thenReturn(Optional.of(
                ReviewChallengeEntity.builder().status("READY").versionNumber(1).diff("[]").build()));
        when(attempt.getDeadline()).thenReturn(Instant.parse("2025-01-01T00:00:00Z"));

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.submitReview(validRequest(1), "student-1"));

        assertEquals(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_INLINE_DEADLINE_PASSED,
                exception.getErrorCode());
        verify(submissions, never()).saveAndFlush(any());
    }

    @Test
    void teacherReadAuthorizedTeacherReturnsSubmission() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);
        ReviewSubmissionEntity submission = ReviewSubmissionEntity.builder()
                .id(java.util.UUID.randomUUID()).attemptId("attempt-1").build();
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.of(submission));

        Optional<ReviewSubmissionEntity> result = service.findByAttemptIdForTeacher("attempt-1", "teacher-1");

        assertEquals(Optional.of(submission), result);
        verify(organizationAccess).requireAttempt(attempt);
    }

    @Test
    void teacherReadUnauthorizedTeacherReceivesAccessDenied() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(teachingAccess.isActiveTeacherOf("teacher-2", "cohort-1")).thenReturn(false);

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.findByAttemptIdForTeacher("attempt-1", "teacher-2"));
        verify(submissions, never()).findByAttemptIdWithComments("attempt-1");
    }

    @Test
    void teacherReadNoCohortCreatorIsAuthorized() {
        when(attempt.getCourseCohortId()).thenReturn(null);
        when(attempt.getPracticalChallenge().getUserCreatorId()).thenReturn("teacher-1");
        ReviewSubmissionEntity submission = ReviewSubmissionEntity.builder()
                .id(java.util.UUID.randomUUID()).attemptId("attempt-1").build();
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.of(submission));

        Optional<ReviewSubmissionEntity> result = service.findByAttemptIdForTeacher("attempt-1", "teacher-1");

        assertEquals(Optional.of(submission), result);
        verify(organizationAccess).requireAttempt(attempt);
        verifyNoInteractions(teachingAccess);
    }

    @Test
    void teacherReadOnlyOfCourseIsAuthorized() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(teachingAccess.isActiveTeacherOf("teacher-ro", "cohort-1")).thenReturn(true);

        ReviewSubmissionEntity submission = ReviewSubmissionEntity.builder()
                .id(UUID.randomUUID()).attemptId("attempt-1").build();
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.of(submission));

        Optional<ReviewSubmissionEntity> result = service.findByAttemptIdForTeacher("attempt-1", "teacher-ro");

        assertEquals(Optional.of(submission), result);
    }

    @Test
    void studentWhoIsNotOwnerReceivesAccessDenied() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(attempt.getStudentId()).thenReturn("student-1");
        when(teachingAccess.isActiveTeacherOf("otro-estudiante", "cohort-1")).thenReturn(false);

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.findByAttemptIdForTeacher("attempt-1", "otro-estudiante"));
    }

    @Test
    void teacherOfAnotherCohortReceivesAccessDenied() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(false);

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.findByAttemptIdForTeacher("attempt-1", "teacher-1"));
    }

    @Test
    void challengeCreatorWithCohortStillNeedsTeachingAssignment() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(challenge.getUserCreatorId()).thenReturn("teacher-1");
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(false);

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.findByAttemptIdForTeacher("attempt-1", "teacher-1"));
    }

    @Test
    void nonCreatorCannotReadUncohortedChallenge() {
        when(attempt.getCourseCohortId()).thenReturn(null);
        when(challenge.getUserCreatorId()).thenReturn("creator-1");

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.findByAttemptIdForTeacher("attempt-1", "teacher-1"));
        verify(submissions, never()).findByAttemptIdWithComments("attempt-1");
    }

    @Test
    void organizationMismatchBlocksTeacherReadBeforeCourseAuthorization() {
        doThrow(new ResourceNotFoundException()).when(organizationAccess).requireAttempt(attempt);

        assertThrows(ResourceNotFoundException.class,
                () -> service.findByAttemptIdForTeacher("attempt-1", "teacher-1"));

        verifyNoInteractions(teachingAccess);
        verify(submissions, never()).findByAttemptIdWithComments("attempt-1");
    }

    @Test
    void gradeReadRequiresTheStudentToOwnTheAttempt() {
        assertThrows(VpcrValidationException.class,
                () -> service.findGradeForStudent("attempt-1", "student-2"));
        verify(submissions, never()).findByAttemptIdWithComments("attempt-1");
    }

    @Test
    void teacherGradeReadUsesTheTeacherAccessPolicy() {
        when(attempt.getCourseCohortId()).thenReturn("cohort-1");
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(false);

        assertThrows(AssessmentAccessDeniedException.class,
                () -> service.findGradeForTeacher("attempt-1", "teacher-1"));
    }

    private AttemptReadAccessPolicy attemptReadAccessPolicy() {
        AttemptReadAccessPolicy policy = new AttemptReadAccessPolicy(teachingAccess);
        policy.setOrganizationAccess(organizationAccess);
        return policy;
    }
}

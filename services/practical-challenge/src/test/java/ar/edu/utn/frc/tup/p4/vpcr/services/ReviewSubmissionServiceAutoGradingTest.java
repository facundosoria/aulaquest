package ar.edu.utn.frc.tup.p4.vpcr.services;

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
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionGradeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Integration of automatic grading into the VPCR submission service. */
class ReviewSubmissionServiceAutoGradingTest {
    private final ReviewSubmissionJpaRepository submissions = mock(ReviewSubmissionJpaRepository.class);
    private final ReviewCommentJpaRepository comments = mock(ReviewCommentJpaRepository.class);
    private final AttemptFreezeService freezer = mock(AttemptFreezeService.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final ReviewChallengeJpaRepository challenges = mock(ReviewChallengeJpaRepository.class);
    private final ReviewContentVersionJpaRepository versions = mock(ReviewContentVersionJpaRepository.class);
    private final ReviewSubmissionGradeJpaRepository grades = mock(ReviewSubmissionGradeJpaRepository.class);
    private final ReviewSubmissionGrader grader = mock(ReviewSubmissionGrader.class);
    private final AttemptReadAccessPolicy accessPolicy = mock(AttemptReadAccessPolicy.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private ReviewSubmissionService service;
    private AttemptEntity attempt;
    private UUID versionId;
    private ReviewContentVersionEntity version;
    private ReviewSubmissionGradeEntity storedGrade;

    @BeforeEach
    void setUp() throws Exception {
        service = new ReviewSubmissionService(submissions, comments, freezer, attempts,
                new ReviewSubmissionContextSupport(attempts, challenges, versions), mapper, accessPolicy,
                grader, grades);
        attempt = mock(AttemptEntity.class);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        versionId = UUID.randomUUID();
        String diff = mapper.writeValueAsString(new ReviewDiffService().diff(
                List.of(new DiffInput("src/Main.java", "one\ntwo\n", "one\nchanged\n"))));
        version = ReviewContentVersionEntity.builder()
                .id(versionId)
                .versionNumber(1)
                .status("READY")
                .diff(diff)
                .content(ReviewChallengeEntity.builder().challengeId("challenge-1").status("READY").build())
                .expectedFindings(List.of())
                .build();
        storedGrade = ReviewSubmissionGradeEntity.builder()
                .id(UUID.randomUUID())
                .attemptId("attempt-1")
                .revision(1)
                .source(ReviewSubmissionGradeEntity.AUTOMATIC)
                .quality(new BigDecimal("50.00"))
                .algorithmVersion(ReviewSubmissionMatcher.ALGORITHM_VERSION)
                .gradedAt(Instant.now())
                .build();
        when(attempt.getId()).thenReturn("attempt-1");
        when(attempt.getStudentId()).thenReturn("student-1");
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        when(attempt.getVpcrContentVersionId()).thenReturn(versionId);
        when(challenge.getId()).thenReturn("challenge-1");
        when(challenge.getChallengeType()).thenReturn(type);
        when(type.getId()).thenReturn("java-virtual-code-review-v1");
        when(attempts.findByIdWithChallengeForUpdate("attempt-1")).thenReturn(Optional.of(attempt));
        when(versions.findByIdAndStatus(any(), any())).thenReturn(Optional.of(version));
        when(submissions.findByAttemptIdWithComments("attempt-1")).thenReturn(Optional.empty());
        when(submissions.saveAndFlush(any(ReviewSubmissionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(comments.saveAll(any())).thenReturn(List.of());
        when(grades.findFirstByAttemptIdOrderByRevisionDesc("attempt-1")).thenReturn(Optional.empty());
        when(grader.grade(eq(attempt), any(ReviewSubmissionEntity.class), eq(version)))
                .thenReturn(storedGrade);
    }

    @Test
    void gradesANewSubmissionAndReturnsTheStoredGrade() {
        assertEquals(versionId, attempt.getVpcrContentVersionId());
        assertTrue(versions.findByIdAndStatus(versionId, "READY").isPresent());
        ReviewSubmissionOutcome outcome = service.submitReview(validRequest(), "student-1");

        assertFalse(outcome.replay());
        assertEquals(storedGrade, outcome.grade());
        verify(grader).grade(eq(attempt), any(ReviewSubmissionEntity.class), eq(version));
        verify(freezer).freezeInline("attempt-1", null, null);
    }

    @Test
    void gradesWithTheCommentsPersistedForTheSubmission() {
        service.submitReview(validRequest(), "student-1");

        ArgumentCaptor<ReviewSubmissionEntity> submission = ArgumentCaptor.forClass(ReviewSubmissionEntity.class);
        verify(grader).grade(eq(attempt), submission.capture(), eq(version));
        assertEquals(1, submission.getValue().getComments().size());
        assertEquals("src/Main.java", submission.getValue().getComments().get(0).getFilePath());
    }

    @Test
    void replaysAnExistingGradeWithoutRegrading() {
        ReviewSubmissionRequest request = validRequest();
        when(submissions.findByAttemptIdWithComments("attempt-1"))
                .thenReturn(Optional.of(existing(request)));
        when(grades.findFirstByAttemptIdOrderByRevisionDesc("attempt-1"))
                .thenReturn(Optional.of(storedGrade));

        ReviewSubmissionOutcome outcome = service.submitReview(request, "student-1");

        assertTrue(outcome.replay());
        assertEquals(storedGrade, outcome.grade());
        verifyNoInteractions(grader);
        verify(freezer, never()).freezeInline(any(), any(), any());
    }

    @Test
    void gradesAnExistingUngradedSubmissionOnReplay() {
        ReviewSubmissionRequest request = validRequest();
        when(submissions.findByAttemptIdWithComments("attempt-1"))
                .thenReturn(Optional.of(existing(request)));

        ReviewSubmissionOutcome outcome = service.submitReview(request, "student-1");

        assertTrue(outcome.replay());
        assertEquals(storedGrade, outcome.grade());
        ArgumentCaptor<ReviewSubmissionEntity> submission = ArgumentCaptor.forClass(ReviewSubmissionEntity.class);
        verify(grader).grade(eq(attempt), submission.capture(), eq(version));
        assertEquals(1, submission.getValue().getComments().size());
        verify(freezer, never()).freezeInline(any(), any(), any());
    }

    @Test
    void propagatesAGraderFailure() {
        when(grader.grade(eq(attempt), any(ReviewSubmissionEntity.class), eq(version)))
                .thenThrow(new IllegalStateException("grading failed"));

        assertThrows(IllegalStateException.class, () -> service.submitReview(validRequest(), "student-1"));
    }

    private ReviewSubmissionRequest validRequest() {
        return ReviewSubmissionRequest.builder().attemptId("attempt-1").decision("APPROVE")
                .comments(List.of(ReviewCommentInput.builder().filePath("src/Main.java").targetType("FILE")
                        .startLine(1).endLine(2).side("NEW").severity("MAJOR").body("Fix this").build()))
                .build();
    }

    private ReviewSubmissionEntity existing(ReviewSubmissionRequest request) {
        String hash = new ReviewSubmissionHashSupport(new ReviewSubmissionCommentNormalizer("\n"))
                .contentHash(request);
        return ReviewSubmissionEntity.builder()
                .id(UUID.randomUUID())
                .attemptId("attempt-1")
                .decision("APPROVE")
                .status("SUBMITTED")
                .contentHash(hash)
                .submittedAt(Instant.now())
                .comments(List.of(ReviewCommentEntity.builder()
                        .id(UUID.randomUUID())
                        .targetType("FILE")
                        .filePath("src/Main.java")
                        .startLine(1)
                        .endLine(2)
                        .side("NEW")
                        .severity("MAJOR")
                        .body("Fix this")
                        .build()))
                .build();
    }
}

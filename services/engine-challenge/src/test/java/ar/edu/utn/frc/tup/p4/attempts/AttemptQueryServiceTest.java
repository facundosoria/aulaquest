package ar.edu.utn.frc.tup.p4.attempts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExperienceBreakdownStore;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRetryPenaltyView;
import ar.edu.utn.frc.tup.p4.attempts.service.GradeRevisionQueries;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptOutcomeViews;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStreaksResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ExperienceBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.RetryPenaltyResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentCorrectionReleaseResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.RewardSuppressionReason;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for G09-HU29 attempt result query. */
@ExtendWith(MockitoExtension.class)
class AttemptQueryServiceTest {

    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID OTHER_CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID OTHER_STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID REVIEW_NODE_ID = UUID.randomUUID();
    private static final UUID REVIEW_VERSION_ID = UUID.randomUUID();
    private static final int CURRENT_VERSION = 2;

    @Mock
    private AttemptRepository attemptRepository;

    @Mock
    private AttemptResultRepository attemptResultRepository;

    @Mock
    private AttemptCriterionScoreRepository criterionScores;

    @Mock
    private CourseAccessClient courseAccessClient;

    @Mock
    private ChallengeRepository challengeRepository;

    @Mock
    private ChallengeVersionRepository challengeVersionRepository;

    @Mock
    private AttemptAcademicFrameQuery academicFrame;

    @Mock
    private RoadmapChallengeWindowClient roadmapWindow;

    @Mock
    private AttemptExperienceBreakdownStore experienceBreakdowns;

    private final AttemptExpirationProperties expirationProperties = new AttemptExpirationProperties(24, 72);

    private final Instant fixedNow = Instant.parse("2026-10-09T12:00:00Z");
    private final Clock clock = Clock.fixed(fixedNow, ZoneOffset.UTC);

    private AttemptQueryService service;

    @BeforeEach
    void setUp() {
        service = new AttemptQueryService(
                attemptRepository,
                attemptResultRepository,
                criterionScores,
                courseAccessClient,
                clock,
                challengeRepository,
                expirationProperties,
                challengeVersionRepository,
                academicFrame, roadmapWindow);
        service.setExperienceBreakdowns(experienceBreakdowns);
        lenient().when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(ChallengeType.THEORETICAL).build()));
    }

    @ParameterizedTest
    @CsvSource({
        "ON_PASS, PASSED, true", "ON_PASS, FAILED, false", "ON_PASS, PENDING, false",
        "AFTER_NODE_CLOSE, PASSED, true", "AFTER_NODE_CLOSE, FAILED, true", "AFTER_NODE_CLOSE, PENDING, false",
        "NEVER, PASSED, false", "NEVER, FAILED, false", "NEVER, PENDING, false"
    })
    void studentReviewAppliesThePinnedReleasePolicy(
            CorrectionRelease release, AcademicResultStatus status, boolean visible) {
        AttemptEntity attempt = nodeReviewAttempt();
        stubReview(attempt, release, status);
        if (release == CorrectionRelease.AFTER_NODE_CLOSE && status != AcademicResultStatus.PENDING) {
            stubWindow(fixedNow.minusSeconds(1));
        }

        assertEquals(new StudentCorrectionReleaseResponse(ATTEMPT_ID, CHALLENGE_ID, release, visible),
                studentCorrectionRelease());
        if (release != CorrectionRelease.AFTER_NODE_CLOSE || status == AcademicResultStatus.PENDING) {
            verifyNoInteractions(roadmapWindow);
        }
    }

    @Test
    void studentReviewFollowsTheCurrentVersionPolicyForAnAttemptMadeOnAnOlderOne() {
        AttemptEntity attempt = nodeReviewAttempt();
        stubReview(attempt, CorrectionRelease.NEVER, AcademicResultStatus.PASSED);
        when(challengeVersionRepository.findById(REVIEW_VERSION_ID)).thenReturn(Optional.of(
                ChallengeVersionEntity.builder().correctionRelease(CorrectionRelease.ON_PASS).build()));
        // A passed attempt: the pinned ON_PASS would release it, the current NEVER does not.
        lenient().when(attemptResultRepository.findByAttemptId(ATTEMPT_ID))
                .thenReturn(Optional.of(reviewResult(AcademicResultStatus.PASSED)));

        assertEquals(new StudentCorrectionReleaseResponse(ATTEMPT_ID, CHALLENGE_ID, CorrectionRelease.NEVER, false),
                studentCorrectionRelease());
    }

    @Test
    void studentReviewDefaultsToOnPassWithoutACurrentVersion() {
        stubReview(nodeReviewAttempt(), CorrectionRelease.NEVER, AcademicResultStatus.PASSED);
        when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL).build()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID))
                .thenReturn(Optional.of(reviewResult(AcademicResultStatus.PASSED)));

        assertEquals(new StudentCorrectionReleaseResponse(ATTEMPT_ID, CHALLENGE_ID, CorrectionRelease.ON_PASS, true),
                studentCorrectionRelease());
    }

    @Test
    void legacyNullSettingDefaultsToOnPassAndMissingResultWithholds() {
        stubReview(nodeReviewAttempt(), null, null);

        assertEquals(new StudentCorrectionReleaseResponse(ATTEMPT_ID, CHALLENGE_ID, CorrectionRelease.ON_PASS, false),
                studentCorrectionRelease());
    }

    @Test
    void afterNodeCloseUsesTheCurrentExclusiveRoadmapCloseNotTheVersionDueDate() {
        AttemptEntity attempt = nodeReviewAttempt();
        stubReview(attempt, CorrectionRelease.AFTER_NODE_CLOSE, AcademicResultStatus.FAILED);
        when(challengeVersionRepository.findByChallengeIdAndVersionNumber(CHALLENGE_ID, CURRENT_VERSION))
                .thenReturn(Optional.of(ChallengeVersionEntity.builder()
                        .correctionRelease(CorrectionRelease.AFTER_NODE_CLOSE)
                        .dueDate(LocalDateTime.ofInstant(fixedNow.plusSeconds(300), clock.getZone())).build()));
        when(roadmapWindow.window(COURSE_ID, CHALLENGE_ID, REVIEW_NODE_ID))
                .thenReturn(window(fixedNow.plusSeconds(1)), window(fixedNow));

        assertFalse(studentCorrectionRelease().correctionVisible());
        assertTrue(studentCorrectionRelease().correctionVisible());
    }

    @Test
    void afterNodeCloseHonorsALaterPersonalClose() {
        AttemptEntity attempt = nodeReviewAttempt();
        attempt.setEffectiveClosesAt(LocalDateTime.ofInstant(fixedNow.plusSeconds(1), clock.getZone()));
        stubReview(attempt, CorrectionRelease.AFTER_NODE_CLOSE, AcademicResultStatus.PASSED);
        stubWindow(fixedNow.minusSeconds(1));

        assertFalse(studentCorrectionRelease().correctionVisible());
        attempt.setEffectiveClosesAt(LocalDateTime.ofInstant(fixedNow, clock.getZone()));
        assertTrue(studentCorrectionRelease().correctionVisible());
    }

    @Test
    void afterNodeCloseWithholdsWithoutARoadmapDeadlineEvenWithAnExpiredPersonalClose() {
        AttemptEntity attempt = nodeReviewAttempt();
        attempt.setEffectiveClosesAt(LocalDateTime.ofInstant(fixedNow.minusSeconds(1), clock.getZone()));
        stubReview(attempt, CorrectionRelease.AFTER_NODE_CLOSE, AcademicResultStatus.PASSED);
        stubWindow(null);

        assertFalse(studentCorrectionRelease().correctionVisible());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void afterNodeCloseWithholdsWhenRoadmapCannotResolveTheWindow(boolean notFound) {
        stubReview(nodeReviewAttempt(), CorrectionRelease.AFTER_NODE_CLOSE, AcademicResultStatus.PASSED);
        when(roadmapWindow.window(COURSE_ID, CHALLENGE_ID, REVIEW_NODE_ID)).thenThrow(notFound
                ? new RoadmapResourceNotFoundException(null) : new RoadmapUnavailableException());

        assertFalse(studentCorrectionRelease().correctionVisible());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void afterNodeCloseWithholdsWithoutCohortOrNode(boolean missingCohort) {
        AttemptEntity attempt = nodeReviewAttempt();
        if (missingCohort) {
            attempt.setCourseId(null);
        } else {
            attempt.setNodeId(null);
        }
        stubReview(attempt, CorrectionRelease.AFTER_NODE_CLOSE, AcademicResultStatus.PASSED);

        assertFalse(studentCorrectionRelease().correctionVisible());
        verifyNoInteractions(roadmapWindow);
    }

    @Test
    void studentReviewWithholdsPreliminaryVerdictDuringManualGrading() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        stubReviewWithPassingResult(attempt);

        assertFalse(studentCorrectionRelease().correctionVisible());
    }

    @Test
    void studentReviewWithholdsCorrectionAfterExceptionalClosure() {
        AttemptEntity attempt = completedAttempt();
        attempt.setClosureReason("CANCELLED");
        stubReviewWithPassingResult(attempt);

        assertFalse(studentCorrectionRelease().correctionVisible());
    }

    @Test
    void studentReviewReadsTheRectifiedVerdictInsteadOfKeepingTheOriginal() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID))
                .thenReturn(Optional.of(reviewResult(AcademicResultStatus.PASSED)))
                .thenReturn(Optional.of(reviewResult(AcademicResultStatus.FAILED)));

        assertTrue(studentCorrectionRelease().correctionVisible());
        assertFalse(studentCorrectionRelease().correctionVisible());
    }

    @ParameterizedTest
    @EnumSource(CorrectionRelease.class)
    void studentReviewWithholdsCorrectionDuringActiveExam(CorrectionRelease release) {
        AttemptEntity attempt = nodeReviewAttempt();
        attempt.setExam(true);
        attempt.setExpiresAt(LocalDateTime.ofInstant(fixedNow.plusSeconds(60), clock.getZone()));
        stubCurrentRelease(release);
        stubReviewWithPassingResult(attempt);

        assertFalse(studentCorrectionRelease().correctionVisible());
        verifyNoInteractions(roadmapWindow);
    }

    @Test
    void studentReviewWithholdsCorrectionUnderLegacyAfterCloseEmbargo() {
        AttemptEntity attempt = nodeReviewAttempt();
        when(challengeVersionRepository.findById(REVIEW_VERSION_ID)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(fixedNow.plusSeconds(60),
                        ZoneId.of("America/Argentina/Buenos_Aires")))
                .build()));
        stubReviewWithPassingResult(attempt);

        assertFalse(studentCorrectionRelease().correctionVisible());
    }

    @Test
    void studentReviewDoesNotFindAnAttemptInAnotherOrganization() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));

        assertThrows(AttemptNotFoundException.class,
                () -> service.getStudentCorrectionRelease(CHALLENGE_ID, ATTEMPT_ID, UUID.randomUUID()));
    }

    @Test
    void studentReviewDoesNotFindAnAttemptUnderAnotherChallenge() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));

        assertThrows(AttemptNotFoundException.class, () -> service.getStudentCorrectionRelease(
                OTHER_CHALLENGE_ID, ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION));
    }

    @Test
    void studentReviewRejectsAPracticalAttempt() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(CHALLENGE_ID).type(ChallengeType.PRACTICAL).build()));

        assertThrows(CourseAccessDeniedException.class, this::studentCorrectionRelease);
    }

    private void stubReviewWithPassingResult(AttemptEntity attempt) {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        lenient().when(attemptResultRepository.findByAttemptId(ATTEMPT_ID))
                .thenReturn(Optional.of(reviewResult(AcademicResultStatus.PASSED)));
    }

    private static AttemptResultEntity reviewResult(AcademicResultStatus status) {
        return AttemptResultEntity.builder().attemptId(ATTEMPT_ID).status(status).build();
    }

    private StudentCorrectionReleaseResponse studentCorrectionRelease() {
        return service.getStudentCorrectionRelease(CHALLENGE_ID, ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    private AttemptEntity nodeReviewAttempt() {
        AttemptEntity attempt = completedAttempt();
        attempt.setNodeId(REVIEW_NODE_ID);
        attempt.setChallengeVersionId(REVIEW_VERSION_ID);
        return attempt;
    }

    private void stubReview(AttemptEntity attempt, CorrectionRelease release, AcademicResultStatus status) {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        stubCurrentRelease(release);
        if (release != CorrectionRelease.NEVER) {
            when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(
                    status == null ? Optional.empty() : Optional.of(reviewResult(status)));
        }
    }

    /** The challenge points at version CURRENT_VERSION, which carries the given release policy. */
    private void stubCurrentRelease(CorrectionRelease release) {
        lenient().when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL).currentVersion(CURRENT_VERSION).build()));
        lenient().when(challengeVersionRepository.findByChallengeIdAndVersionNumber(CHALLENGE_ID, CURRENT_VERSION))
                .thenReturn(Optional.of(ChallengeVersionEntity.builder().correctionRelease(release).build()));
    }

    private void stubWindow(Instant until) {
        when(roadmapWindow.window(COURSE_ID, CHALLENGE_ID, REVIEW_NODE_ID)).thenReturn(window(until));
    }

    private static RoadmapChallengeWindow window(Instant until) {
        return new RoadmapChallengeWindow(CHALLENGE_ID, COURSE_ID, null,
                until == null ? null : OffsetDateTime.ofInstant(until, ZoneOffset.UTC));
    }

    @Test
    void studentSeesOwnStartedAttemptWithoutScore() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.now().minusMinutes(10))
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(AttemptStatus.STARTED, response.status());
        assertNull(response.score());
        assertNull(response.verdict());
        assertNull(response.coins());
        assertNull(response.experience());
    }

    @Test
    void startedSynchronousAttemptDoesNotExposeAnAsyncPhase() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setStatus(AttemptStatus.STARTED);
        attempt.setCountsTowardBudget(null);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID,
                TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.provisioningPhase());
    }

    @Test
    void staffAnnulledAttemptDoesNotExposeACompensationPhase() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setStatus(AttemptStatus.FAILED);
        attempt.setClosureReason("CANCELLED");
        attempt.setCountsTowardBudget(Boolean.FALSE);
        attempt.setStaffAnnulled(Boolean.TRUE);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID,
                TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.provisioningPhase());
    }

    @Test
    void studentSeesOwnPendingAttemptWithoutScore() {
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(ATTEMPT_ID, response.attemptId());
        assertEquals(AttemptStatus.SUBMITTED, response.status());
        assertNull(response.score());
        assertNull(response.verdict());
        assertNull(response.coins());
        assertNull(response.experience());
    }

    @Test
    void studentDoesNotSeeTheCorrectorsPreliminaryResultWhileTheManualGradeIsPending() {
        AttemptEntity attempt = completedAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(AttemptStatus.PENDING_MANUAL, response.status());
        assertNull(response.score());
        assertNull(response.verdict());
        assertNull(response.coins());
        assertNull(response.experience());
    }

    @Test
    void professorStillSeesThePreliminaryResultWhileTheManualGradeIsPending() {
        AttemptEntity attempt = completedAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(courseAccessClient.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertEquals(new BigDecimal("8.50"), response.score());
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
    }

    @Test
    void studentSeesTheExperienceBreakdownOfTheClosedAttempt() {
        AttemptEntity attempt = completedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(experienceBreakdowns.find(ATTEMPT_ID, 50, new BigDecimal("10.00"))).thenReturn(Optional.of(new ExperienceBreakdown(50,
                List.of(new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("50.00"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.AI_ADJUSTMENT,
                        new BigDecimal("38"), null, null, -9)))));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNotNull(response.experienceBreakdown());
        assertEquals(50, response.experienceBreakdown().totalAwarded());
        assertEquals(ExperienceBreakdown.AI_ADJUSTMENT, response.experienceBreakdown().modifiers().getFirst().type());
    }

    @Test
    void splitsTheBaseRowOfAnAwardFrozenBeforeTheRubricCriteriaWereStored() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("code_quality", null, "30.00", "100", "30.00"),
                criterion("functional_correctness", null, "70.00", "100", "70.00")));
        when(experienceBreakdowns.find(ATTEMPT_ID, 50, new BigDecimal("10.00"))).thenReturn(Optional.of(
                new ExperienceBreakdown(50,
                        List.of(new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW,
                                new BigDecimal("50.00"))),
                        List.of())));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(List.of("criterion-code_quality", "criterion-functional_correctness"),
                response.experienceBreakdown().rows().stream()
                        .map(ExperienceBreakdownResponse.Row::rowId).toList());
        assertEquals(0, new BigDecimal("15.00").compareTo(
                response.experienceBreakdown().rows().getFirst().xpAwarded()));
        assertEquals(0, new BigDecimal("35.00").compareTo(
                response.experienceBreakdown().rows().getLast().xpAwarded()));
        assertEquals(50, response.experienceBreakdown().totalAwarded());
    }

    @Test
    void keepsTheStoredRowsOfAnAwardThatWasAlreadySplit() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("code_quality", null, "30.00", "100", "30.00")));
        when(experienceBreakdowns.find(ATTEMPT_ID, 50, new BigDecimal("10.00"))).thenReturn(Optional.of(
                new ExperienceBreakdown(50,
                        List.of(new ExperienceBreakdown.Row("criterion-code_quality", new BigDecimal("40.00")),
                                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("10.00"))),
                        List.of())));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(List.of("criterion-code_quality", ExperienceBreakdown.BASE_ROW),
                response.experienceBreakdown().rows().stream()
                        .map(ExperienceBreakdownResponse.Row::rowId).toList());
        assertEquals(0, new BigDecimal("40.00").compareTo(
                response.experienceBreakdown().rows().getFirst().xpAwarded()));
    }

    @Test
    void resultClosedBeforeTheBreakdownWasRecordedExposesNone() {
        AttemptEntity attempt = completedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(experienceBreakdowns.find(ATTEMPT_ID, 50, new BigDecimal("10.00"))).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.experienceBreakdown());
        assertEquals(50, response.experience());
    }

    @Test
    void studentDoesNotSeeTheExperienceBreakdownWhileTheManualGradeIsPending() {
        AttemptEntity attempt = completedAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.experienceBreakdown());
        verifyNoInteractions(experienceBreakdowns);
    }

    @Test
    void studentSeesTheResultOnceTheManualGradeClosedTheAttempt() {
        AttemptEntity attempt = completedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(AttemptStatus.COMPLETED, response.status());
        assertEquals(new BigDecimal("8.50"), response.score());
    }

    @Test
    void studentSeesOwnCompletedAttemptWithFullResult() {
        AttemptEntity attempt = completedAttempt();
        AttemptResultEntity result = completedResult();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(new BigDecimal("8.50"), response.score());
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
        assertEquals(new BigDecimal("10.00"), response.coins());
        assertEquals(50, response.experience());
    }

    @Test
    void studentCanQueryTheoreticalAttemptResult() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .startedAt(LocalDateTime.now().minusMinutes(20))
                .submittedAt(LocalDateTime.now().minusMinutes(10))
                .completedAt(LocalDateTime.now().minusMinutes(5))
                .resolutionDurationSeconds(600L)
                .coins(new BigDecimal("15.00"))
                .experience(75)
                .build();
        AttemptResultEntity result = completedResult();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(ATTEMPT_ID, response.attemptId());
        assertEquals(AttemptStatus.COMPLETED, response.status());
        assertEquals(600L, response.resolutionDurationSeconds());
        assertEquals(new BigDecimal("8.50"), response.score());
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
    }

    @Test
    void studentCanQueryPracticalAttemptResultWithClosureReason() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.FAILED)
                .startedAt(LocalDateTime.now().minusMinutes(40))
                .submittedAt(LocalDateTime.now().minusMinutes(15))
                .completedAt(LocalDateTime.now().minusMinutes(10))
                .resolutionDurationSeconds(1500L)
                .practicalCorrectionReason("BUILD_FAILURE")
                .closureReason("CANCELLED")
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(ATTEMPT_ID, response.attemptId());
        assertEquals(AttemptStatus.FAILED, response.status());
        assertEquals(1500L, response.resolutionDurationSeconds());
        assertEquals("CANCELLED", response.closureReason());
        assertNull(response.score());
    }

    @Test
    void studentCannotSeeAnotherStudentsAttempt() {
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThrows(AttemptOwnershipException.class,
                () -> service.getResult(CHALLENGE_ID, ATTEMPT_ID, OTHER_STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false));
    }

    @Test
    void throwsNotFoundWhenAttemptDoesNotExist() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThrows(AttemptNotFoundException.class,
                () -> service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false));
    }

    @Test
    void throwsNotFoundWhenAttemptBelongsToDifferentChallenge() {
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThrows(AttemptNotFoundException.class,
                () -> service.getResult(OTHER_CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false));
    }

    @Test
    void professorWithCourseAccessSeesAttempt() {
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(courseAccessClient.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertEquals(ATTEMPT_ID, response.attemptId());
    }

    @Test
    void professorWithoutCourseAccessIsDenied() {
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(courseAccessClient.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThrows(CourseAccessDeniedException.class,
                () -> service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true));
    }

    @Test
    void adminCanSeeAttemptWithoutOwnershipOrCourseCheck() {
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, ADMIN_ID, TestOrganizations.TEST_ORGANIZATION, false, false);

        assertEquals(ATTEMPT_ID, response.attemptId());
        verify(courseAccessClient, never()).belongsToProfessor(ADMIN_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    private AttemptEntity submittedAttempt() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.SUBMITTED)
                .startedAt(LocalDateTime.now().minusMinutes(30))
                .submittedAt(LocalDateTime.now().minusMinutes(5))
                .build();
    }

    private AttemptEntity completedAttempt() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .startedAt(LocalDateTime.now().minusMinutes(30))
                .submittedAt(LocalDateTime.now().minusMinutes(5))
                .completedAt(LocalDateTime.now().minusMinutes(2))
                .coins(new BigDecimal("10.00"))
                .experience(50)
                .build();
    }

    private AttemptResultEntity completedResult() {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .score(new BigDecimal("8.50"))
                .status(AcademicResultStatus.PASSED)
                .idempotencyKey(ATTEMPT_ID.toString())
                .evaluatedAt(LocalDateTime.now().minusMinutes(2))
                .createdBy(STUDENT_ID)
                .createdAt(LocalDateTime.now().minusMinutes(2))
                .build();
    }

    @Test
    void serviceTokenCanQueryTheoreticalAttemptAndGetsCorrectionDeadline() {
        LocalDateTime submittedAt = LocalDateTime.parse("2026-10-10T10:00:00");
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.SUBMITTED)
                .startedAt(submittedAt.minusMinutes(45))
                .submittedAt(submittedAt)
                .resolutionDurationSeconds(2700L)
                .build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, null, TestOrganizations.TEST_ORGANIZATION, false, false, true);

        assertEquals(AttemptStatus.SUBMITTED, response.status());
        Instant expectedDeadline = Instant.parse("2026-10-13T10:00:00Z");
        assertEquals(expectedDeadline, response.correctionDeadline());
    }

    @Test
    void serviceTokenCannotQueryPracticalAttempt() {
        when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(ChallengeType.PRACTICAL).build()));
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThrows(CourseAccessDeniedException.class,
                () -> service.getResult(CHALLENGE_ID, ATTEMPT_ID, null, TestOrganizations.TEST_ORGANIZATION, false, false, true));
    }

    @Test
    void startedTheoreticalAttemptHasNullCorrectionDeadline() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.now().minusMinutes(10))
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(AttemptStatus.STARTED, response.status());
        assertNull(response.correctionDeadline());
    }

    @Test
    void studentSeesResultWhenChallengeVersionNotFound() {
        UUID missingVersionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt();
        attempt.setChallengeVersionId(missingVersionId);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(new BigDecimal("8.50"), response.score());
    }

    @Test
    void submittedPracticalAttemptHasNullCorrectionDeadline() {
        when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(ChallengeType.PRACTICAL).build()));
        AttemptEntity attempt = submittedAttempt();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(AttemptStatus.SUBMITTED, response.status());
        assertNull(response.correctionDeadline());
    }

    @Test
    void submittedAttemptWithoutSubmittedAtHasNullCorrectionDeadline() {
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(null);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(AttemptStatus.SUBMITTED, response.status());
        assertNull(response.correctionDeadline());
    }

    @Test
    void submittedAttemptWhenExpirationPropertiesNullFallsBackToDefaultDeadline() {
        AttemptQueryService serviceWithoutProperties = new AttemptQueryService(
                attemptRepository,
                attemptResultRepository,
                criterionScores,
                courseAccessClient,
                clock,
                challengeRepository,
                null,
                challengeVersionRepository,
                academicFrame, roadmapWindow);

        LocalDateTime submittedAt = LocalDateTime.parse("2026-10-10T10:00:00");
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(submittedAt);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = serviceWithoutProperties.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(Instant.parse("2026-10-13T10:00:00Z"), response.correctionDeadline());
    }

    @Test
    void submittedTheoreticalAttemptConvertsSubmittedAtUsingNonUtcClockZone() {
        ZoneId nonUtcZone = ZoneId.of("America/Argentina/Buenos_Aires");
        Clock nonUtcClock = Clock.fixed(Instant.parse("2026-10-10T12:00:00Z"), nonUtcZone);

        AttemptQueryService serviceWithNonUtcClock = new AttemptQueryService(
                attemptRepository,
                attemptResultRepository,
                criterionScores,
                courseAccessClient,
                nonUtcClock,
                challengeRepository,
                expirationProperties,
                challengeVersionRepository,
                academicFrame, roadmapWindow);

        LocalDateTime submittedAt = LocalDateTime.parse("2026-10-10T10:00:00");
        AttemptEntity attempt = submittedAttempt();
        attempt.setSubmittedAt(submittedAt);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = serviceWithNonUtcClock.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        Instant expectedDeadline = submittedAt.atZone(nonUtcZone).toInstant().plus(Duration.ofHours(72));
        assertEquals(expectedDeadline, response.correctionDeadline());
    }

    // --- Correction reference (#316) ---------------------------------------------------------

    @Test
    void studentSeesTheCorrectionThatSetTheResult() {
        AttemptEntity attempt = completedAttempt();
        attempt.setCorrectionId("corr-1");
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals("corr-1", response.correctionId());
        assertEquals(new BigDecimal("8.50"), response.score());
    }

    @Test
    void anAttemptCorrectedBeforeTheReferenceExistedAnswersNull() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.correctionId());
        assertEquals(new BigDecimal("8.50"), response.score());
    }

    @Test
    void anUncorrectedAttemptHasNoCorrectionReference() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(submittedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.correctionId());
    }

    @Test
    void professorSeesTheCorrectionReferenceOfTheirCourse() {
        AttemptEntity attempt = completedAttempt();
        attempt.setCorrectionId("corr-2");
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(courseAccessClient.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertEquals("corr-2", response.correctionId());
    }

    @Test
    void theCorrectionReferenceIsHiddenWithTheResultBeforeTheChallengeCloses() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .correctionId("corr-3")
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(fixedNow.plus(Duration.ofHours(2)), ZoneOffset.UTC))
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.score());
        assertNull(response.correctionId());
        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores);
    }

    @Test
    void studentCannotSeeScoreBeforeClosesAtWhenResultsVisibilityIsAfterClose() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(fixedNow.plus(Duration.ofHours(2)), ZoneOffset.UTC))
                .build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.score());
        assertNull(response.verdict());
        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores);
    }

    @Test
    void examAttemptWithholdsFeedbackUntilTheSessionCloses() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .nodeExamMode(true)
                .expiresAt(LocalDateTime.ofInstant(fixedNow.plus(Duration.ofHours(1)), ZoneOffset.UTC))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.score());
        assertNull(response.verdict());
        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores);
    }

    @Test
    void gateExamFlagWithholdsFeedbackUntilTheSessionCloses() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .isExam(true)
                .nodeExamMode(false)
                .correctionId("exam-correction")
                .expiresAt(LocalDateTime.ofInstant(fixedNow.plus(Duration.ofHours(1)), ZoneOffset.UTC))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION,
                true, false);

        assertNull(response.score());
        assertNull(response.verdict());
        assertNull(response.correctionId());
        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores);
    }

    @Test
    void examAttemptRevealsFeedbackOnceTheSessionClosed() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .nodeExamMode(true)
                .expiresAt(LocalDateTime.ofInstant(fixedNow.minus(Duration.ofMinutes(5)), ZoneOffset.UTC))
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(0, response.score().compareTo(BigDecimal.valueOf(85)));
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
    }

    @Test
    void openExamRevealsScoreAndVerdictToStudentWhenResultsAreManuallyPublished() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .isExam(true)
                .nodeExamMode(true)
                .correctionId("exam-correction")
                .expiresAt(LocalDateTime.ofInstant(fixedNow.plus(Duration.ofHours(1)), ZoneOffset.UTC))
                .resultsPublishedAt(fixedNow)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID,
                TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(0, response.score().compareTo(BigDecimal.valueOf(85)));
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
        assertEquals("exam-correction", response.correctionId());
    }

    @Test
    void studentCannotSeeScoreWhenResultsVisibilityIsAfterCloseAndDueDateIsNull() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(null)
                .build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.score());
        assertNull(response.verdict());
    }

    @Test
    void studentCanSeeScoreAfterClosesAtWhenResultsVisibilityIsAfterClose() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(fixedNow.minus(Duration.ofMinutes(10)),
                        ZoneId.of("America/Argentina/Buenos_Aires")))
                .build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(BigDecimal.valueOf(85), response.score());
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
    }

    @ParameterizedTest
    @ValueSource(strings = {"UTC", "America/Argentina/Buenos_Aires", "Asia/Tokyo"})
    void afterCloseVisibilityUsesBackfillZoneRegardlessOfClockZone(String clockZone) {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.parse("2026-10-09T09:00:00"))
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

        Clock beforeDeadline = Clock.fixed(fixedNow.minusSeconds(1), ZoneId.of(clockZone));
        AttemptQueryService beforeService = new AttemptQueryService(
                attemptRepository, attemptResultRepository, criterionScores, courseAccessClient, beforeDeadline,
                challengeRepository, expirationProperties, challengeVersionRepository, academicFrame, roadmapWindow);
        AttemptResultResponse hidden = beforeService.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertNull(hidden.score());
        assertNull(hidden.verdict());

        AttemptQueryService atDeadlineService = new AttemptQueryService(
                attemptRepository, attemptResultRepository, criterionScores, courseAccessClient,
                Clock.offset(beforeDeadline, Duration.ofSeconds(1)),
                challengeRepository, expirationProperties, challengeVersionRepository, academicFrame, roadmapWindow);
        AttemptResultResponse visible = atDeadlineService.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertEquals(BigDecimal.valueOf(85), visible.score());
        assertEquals(AcademicResultStatus.PASSED, visible.verdict());
    }

    @Test
    void professorCanSeeScoreEvenBeforeClosesAtWhenResultsVisibilityIsAfterClose() {
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .attemptId(ATTEMPT_ID)
                .score(BigDecimal.valueOf(85))
                .status(AcademicResultStatus.PASSED)
                .build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(result));
        when(courseAccessClient.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertEquals(BigDecimal.valueOf(85), response.score());
        assertEquals(AcademicResultStatus.PASSED, response.verdict());
        // The version is still read for the retry penalty of counted_score (#316), never to hide it.
        assertEquals(0, new BigDecimal("85.00").compareTo(response.countedScore()));
    }

    // --- Rubric breakdown (G09-HU29) --------------------------------------------------------------

    @Test
    void exposesTheRubricBreakdownOrderedByCriterionId() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("code_quality", "Calidad", "30.00", "65", "19.50"),
                criterion("functional_correctness", "Funciona", "70.00", "90", "63.00")));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(2, response.criteria().size());
        AttemptCriterionResponse first = response.criteria().get(0);
        assertEquals("code_quality", first.criterionId());
        assertEquals("Calidad", first.label());
        assertEquals(0, new BigDecimal("30.00").compareTo(first.weight()));
        assertEquals(0, new BigDecimal("65").compareTo(first.score()));
        assertEquals(0, new BigDecimal("19.50").compareTo(first.contribution()));
        assertEquals("functional_correctness", response.criteria().get(1).criterionId());
        assertEquals(0, new BigDecimal("63.00").compareTo(response.criteria().get(1).contribution()));
    }

    @Test
    void rectifiedResultsKeepTheirRevisionAndOriginalRubricBreakdown() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        service.setRevisionQueries(revisions);
        var summary = new AttemptRectificationSummaryResponse(2, "PRACTICAL", 2,
                new BigDecimal("95"), fixedNow);
        when(revisions.summary(ATTEMPT_ID)).thenReturn(summary);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        AttemptResultEntity rectified = completedResult();
        rectified.setScore(new BigDecimal("95"));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(rectified));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("functional_correctness", null, "100", "77", "77.00")));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(new BigDecimal("95"), response.score());
        assertEquals(summary, response.rectification());
        assertEquals(1, response.criteria().size());
        assertEquals(0, new BigDecimal("77").compareTo(response.criteria().getFirst().score()));
    }

    @Test
    void mapsScoringGuidanceAndFeedbackLanguageAndKeepsLegacyRowsNull() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        AttemptCriterionScoreEntity guided = criterion("clarity", "Claridad", "50.00", "90", "45.00");
        guided.setSource(CriterionSource.NON_DETERMINISTIC);
        guided.setScoringGuidance("Evalua la estructura del codigo.");
        guided.setFeedbackLanguage("es");
        AttemptCriterionScoreEntity legacy = criterion("tests", "Tests", "50.00", "80", "40.00");
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(guided, legacy));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        AttemptCriterionResponse first = response.criteria().get(0);
        assertEquals("Evalua la estructura del codigo.", first.scoringGuidance());
        assertEquals("es", first.feedbackLanguage());
        AttemptCriterionResponse second = response.criteria().get(1);
        assertNull(second.scoringGuidance());
        assertNull(second.feedbackLanguage());
    }

    @Test
    void keepsAStoredCriterionWithoutALabel() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("functional_correctness", null, "100", "77", "77.00")));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(1, response.criteria().size());
        assertNull(response.criteria().getFirst().label());
    }

    @Test
    void answersAnEmptyBreakdownWhileTheStudentSeesNoResultYet() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(submittedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores);
    }

    @Test
    void answersAnEmptyBreakdownForAStudentWhoseManualGradeIsPending() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        service.setRevisionQueries(revisions);
        AttemptEntity attempt = completedAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.score());
        assertNull(response.rectification());
        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores, revisions);
    }

    @Test
    void answersAnEmptyBreakdownWhenTheAttemptHasNoneStored() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of());

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertTrue(response.criteria().isEmpty());
    }

    @Test
    void professorSeesTheBreakdownOfTheirCourse() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(courseAccessClient.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("functional_correctness", "Funciona", "100", "90", "90.00")));

        AttemptResultResponse response = service.getResult(CHALLENGE_ID, ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertEquals(1, response.criteria().size());
        assertEquals("functional_correctness", response.criteria().getFirst().criterionId());
    }

    // --- Academic frame of the pinned version (G09-HU29) ------------------------------------------

    @Test
    void exposesTheAcademicFrameOfThePinnedVersion() {
        AttemptEntity attempt = completedAttempt();
        attempt.setRequiredMinimumsMet(true);
        UUID versionId = UUID.randomUUID();
        attempt.setChallengeVersionId(versionId);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(challengeVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(academicFrame.of(attempt, version))
                .thenReturn(new AttemptAcademicFrameQuery.Frame(100, 60, 110, true));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(Integer.valueOf(100), response.maxExperience());
        assertEquals(Integer.valueOf(60), response.approvalThreshold());
        assertEquals(Integer.valueOf(110), response.maxScore());
        assertEquals(Boolean.TRUE, response.thresholdInclusive());
        assertEquals(Boolean.TRUE, response.requiredMinimumsMet());
    }

    @Test
    void preservesUnknownMinimumsForAVisibleLegacyResult() {
        AttemptEntity attempt = completedAttempt();
        attempt.setRequiredMinimumsMet(null);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(new BigDecimal("8.50"), response.score());
        assertNull(response.requiredMinimumsMet());
    }

    @Test
    void reportsAMissedMinimumOnlyTogetherWithAVisibleResult() {
        AttemptEntity attempt = completedAttempt();
        attempt.setRequiredMinimumsMet(false);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse visible = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertEquals(Boolean.FALSE, visible.requiredMinimumsMet());

        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        AttemptResultResponse hidden = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertNull(hidden.requiredMinimumsMet());
    }

    @Test
    void exposesThePublishedCriterionDetail() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(detailedCriterion()));

        AttemptCriterionResponse criterion = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false).criteria().getFirst();

        assertEquals("Funcionalidad", criterion.label());
        assertEquals("Pruebas automaticas de tu codigo.", criterion.description());
        assertEquals(CriterionSource.DETERMINISTIC, criterion.source());
        assertEquals(0, new BigDecimal("70").compareTo(criterion.effectiveWeight()));
        assertEquals(0, new BigDecimal("60").compareTo(criterion.minimum()));
        assertEquals(Boolean.TRUE, criterion.minimumMet());
        assertEquals("7 de 14 casos", criterion.feedback());
        assertFalse(criterion.notApplicable());
    }

    @Test
    void reportsTheConfiguredWeightWhenTheCorrectionPublishedNoRedistribution() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("functional_correctness", "Funciona", "100", "90", "90.00")));

        AttemptCriterionResponse criterion = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false).criteria().getFirst();

        assertEquals(0, new BigDecimal("100").compareTo(criterion.effectiveWeight()));
        assertNull(criterion.description());
        assertNull(criterion.source());
        assertNull(criterion.minimum());
        assertNull(criterion.minimumMet());
        assertNull(criterion.feedback());
    }

    @Test
    void reportsZeroEffectiveWeightForAnExcludedCriterionWithoutExplicitWeight() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        AttemptCriterionScoreEntity excluded = criterion("manual_review", "Review", "20", "0", "0");
        excluded.setNotApplicable(true);
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(excluded));

        AttemptCriterionResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false).criteria().getFirst();

        assertTrue(response.notApplicable());
        assertEquals(0, BigDecimal.ZERO.compareTo(response.effectiveWeight()));
        assertEquals(0, BigDecimal.ZERO.compareTo(response.contribution()));
    }

    @Test
    void anIdeTutorialExplainsItsSuppressionWithItsOwnReasonNotAlreadyApproved() {
        when(challengeRepository.findById(CHALLENGE_ID)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(ChallengeType.PRACTICAL)
                .ideTutorial(true).build()));
        AttemptEntity attempt = completedAttempt();
        attempt.setRewardsSuppressed(true);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(RewardSuppressionReason.IDE_TUTORIAL, response.rewardsSuppressionReason());
    }

    @Test
    void populatesOptionalOutcomeViewsStreaksSuppressionAndCompensationPhase() {
        AttemptOutcomeViews outcomeViews = mock(AttemptOutcomeViews.class);
        StreakService streakService = mock(StreakService.class);
        AttemptLiquidationConfirmationRepository confirmations = mock(AttemptLiquidationConfirmationRepository.class);
        AttemptLiquidationRejectionRepository rejections = mock(AttemptLiquidationRejectionRepository.class);
        service.setOutcomeViews(outcomeViews);
        service.setStreakService(streakService);
        service.setLiquidationConfirmations(confirmations);
        service.setLiquidationRejections(rejections);

        AttemptEntity attempt = completedAttempt();
        attempt.setRewardsSuppressed(true);
        attempt.setReleaseReconciliationRequired(true);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptLiquidationConfirmationResponse confirmation = mock(AttemptLiquidationConfirmationResponse.class);
        AttemptLiquidationRejectionResponse rejection = mock(AttemptLiquidationRejectionResponse.class);
        AttemptStreaksResponse streaks = mock(AttemptStreaksResponse.class);
        when(outcomeViews.confirmationViews(List.of(ATTEMPT_ID))).thenReturn(Map.of(ATTEMPT_ID, confirmation));
        when(outcomeViews.rejectionViews(List.of(ATTEMPT_ID))).thenReturn(Map.of(ATTEMPT_ID, rejection));
        when(streakService.streaksOf(attempt)).thenReturn(Optional.of(streaks));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(RewardSuppressionReason.ALREADY_APPROVED, response.rewardsSuppressionReason());
        assertEquals(confirmation, response.accountingSettlement());
        assertEquals(rejection, response.accountingRejection());
        assertEquals(streaks, response.streaks());
        assertEquals(AttemptProvisioningPhase.COMPENSATION_REJECTED, response.provisioningPhase());
    }

    @Test
    void populatesRetryPenaltyStakeForOpenAttemptWhenPenaltyViewIsConfigured() {
        AttemptRetryPenaltyView retryPenalties = mock(AttemptRetryPenaltyView.class);
        service.setRetryPenalties(retryPenalties);

        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(2)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.now().minusMinutes(5))
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.empty());
        RetryPenaltyResponse stake = mock(RetryPenaltyResponse.class);
        when(retryPenalties.of(attempt, null)).thenReturn(stake);

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNotNull(response.experienceBreakdown());
        assertEquals(stake, response.experienceBreakdown().retryPenalty());
    }

    @Test
    void separatesOriginalCriteriaFromAppliedRectificationAndSplitsExperienceWithCurrentShares() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        AttemptExperienceBreakdownStore breakdowns = mock(AttemptExperienceBreakdownStore.class);
        service.setRevisionQueries(revisions);
        service.setExperienceBreakdowns(breakdowns);

        var revC1 = new AttemptRectifiedCriterionResponse("c1", "C1", null, CriterionSource.DETERMINISTIC,
                new BigDecimal("60"), new BigDecimal("60"), false, null, null,
                new BigDecimal("80"), new BigDecimal("48.00"), null, null, null, "CRITERION", null);
        var revC2 = new AttemptRectifiedCriterionResponse("c2", "C2", null, CriterionSource.NON_DETERMINISTIC,
                new BigDecimal("40"), new BigDecimal("40"), false, null, null,
                new BigDecimal("80"), new BigDecimal("32.00"), null, null, null, "CRITERION", null);
        var summary = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("80.00"), fixedNow, List.of(revC1, revC2), "APPLIED");
        when(revisions.summary(ATTEMPT_ID)).thenReturn(summary);

        AttemptEntity attempt = completedAttempt();
        attempt.setExperience(80);
        AttemptResultEntity rectified = completedResult();
        rectified.setScore(new BigDecimal("80"));
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(rectified));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("c1", "C1", "60", "40", "24.00"),
                criterion("c2", "C2", "40", "80", "32.00")));
        when(breakdowns.find(ATTEMPT_ID, 80, attempt.getCoins())).thenReturn(Optional.of(new ExperienceBreakdown(
                80, BigDecimal.ZERO,
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("80"))), List.of())));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(0, new BigDecimal("40").compareTo(response.criteria().get(0).score()));
        assertEquals(0, new BigDecimal("80").compareTo(response.criteria().get(1).score()));
        assertEquals(0, new BigDecimal("80").compareTo(response.rectification().criteria().get(0).score()));
        assertEquals(0, new BigDecimal("48.00").compareTo(response.rectification().criteria().get(0).contribution()));
        assertEquals("APPLIED", response.rectification().status());

        var rows = response.experienceBreakdown().rows();
        assertEquals(2, rows.size());
        assertEquals("criterion-c1", rows.get(0).rowId());
        assertEquals(0, new BigDecimal("48.00").compareTo(rows.get(0).xpAwarded()));
        assertEquals("criterion-c2", rows.get(1).rowId());
        assertEquals(0, new BigDecimal("32.00").compareTo(rows.get(1).xpAwarded()));
    }

    @Test
    void splitsBaseExperienceUsingAppliedDimensionRectificationSharesAndPreservesCapped() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        AttemptExperienceBreakdownStore breakdowns = mock(AttemptExperienceBreakdownStore.class);
        service.setRevisionQueries(revisions);
        service.setExperienceBreakdowns(breakdowns);

        var correctness = new AttemptRectifiedCriterionResponse("CORRECTNESS", "Correctness", null, null,
                new BigDecimal("80"), new BigDecimal("80"), false, null, null,
                new BigDecimal("49"), new BigDecimal("39.20"), null, null, null, "DIMENSION", Boolean.FALSE);
        var style = new AttemptRectifiedCriterionResponse("STYLE", "Style", null, null,
                new BigDecimal("20"), new BigDecimal("20"), false, null, null,
                new BigDecimal("100"), BigDecimal.ZERO, null, null, null, "DIMENSION", Boolean.TRUE);
        var summary = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("39.20"), fixedNow, List.of(correctness, style), "APPLIED");
        when(revisions.summary(ATTEMPT_ID)).thenReturn(summary);

        AttemptEntity attempt = completedAttempt();
        attempt.setExperience(70);
        AttemptResultEntity rectified = completedResult();
        rectified.setScore(new BigDecimal("39.20"));
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(rectified));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of());
        when(breakdowns.find(ATTEMPT_ID, 70, attempt.getCoins())).thenReturn(Optional.of(new ExperienceBreakdown(
                70, BigDecimal.ZERO,
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("70"))), List.of())));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(Boolean.TRUE, response.rectification().criteria().get(1).capped());
        var rows = response.experienceBreakdown().rows();
        assertEquals(2, rows.size());
        assertEquals("dimension-CORRECTNESS", rows.get(0).rowId());
        assertEquals(0, new BigDecimal("70.00").compareTo(rows.get(0).xpAwarded()));
        assertEquals("dimension-STYLE", rows.get(1).rowId());
        assertEquals(0, BigDecimal.ZERO.compareTo(rows.get(1).xpAwarded()));
    }

    @Test
    void firstConflictRevisionKeepsOriginalCriteriaAndExposesEmptyRectificationCriteria() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        service.setRevisionQueries(revisions);
        var conflictSummary = new AttemptRectificationSummaryResponse(
                1, "PRACTICAL", 1, null, null, List.of(), "CONFLICT");
        when(revisions.summary(ATTEMPT_ID)).thenReturn(conflictSummary);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(completedAttempt()));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of(
                criterion("c1", "Original C1", "100", "56", "56.00")));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNotNull(response.rectification());
        assertEquals("CONFLICT", response.rectification().status());
        assertEquals(1, response.rectification().resultRevision());
        assertEquals(1, response.rectification().sourceRevision());
        assertNull(response.rectification().sourceQuality());
        assertTrue(response.rectification().criteria().isEmpty());
        assertEquals(1, response.criteria().size());
        assertEquals(0, new BigDecimal("56").compareTo(response.criteria().getFirst().score()));
    }

    @Test
    void hidesRectificationWithCriteriaWhenScoreIsMaskedForStudent() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        service.setRevisionQueries(revisions);
        var rectRow = new AttemptRectifiedCriterionResponse("c1", "C1", null, CriterionSource.DETERMINISTIC,
                new BigDecimal("100"), new BigDecimal("100"), false, null, null,
                new BigDecimal("90"), new BigDecimal("90.00"), null, null, null, "CRITERION", null);
        lenient().when(revisions.summary(ATTEMPT_ID)).thenReturn(new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("90.00"), fixedNow, List.of(rectRow), "APPLIED"));
        AttemptEntity attempt = completedAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertNull(response.score());
        assertNull(response.rectification());
        assertTrue(response.criteria().isEmpty());
        verifyNoInteractions(criterionScores, revisions);
    }

    @Test
    void getResultKeepsOriginalRequiredMinimumsMetSeparateFromRectificationEffectiveMinimums() {
        GradeRevisionQueries revisions = mock(GradeRevisionQueries.class);
        service.setRevisionQueries(revisions);
        var summary = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("80.00"), fixedNow, List.of(), "APPLIED", Boolean.TRUE);
        when(revisions.summary(ATTEMPT_ID)).thenReturn(summary);
        AttemptEntity attempt = completedAttempt();
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptResultRepository.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.of(completedResult()));
        when(criterionScores.findByAttemptIdOrderByCriterionId(ATTEMPT_ID)).thenReturn(List.of());

        AttemptResultResponse response = service.getResult(
                CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertEquals(Boolean.FALSE, response.requiredMinimumsMet());
        assertNotNull(response.rectification());
        assertEquals(Boolean.TRUE, response.rectification().requiredMinimumsMet());
    }

    private static AttemptCriterionScoreEntity detailedCriterion() {
        return AttemptCriterionScoreEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .criterionId("functional_correctness")
                .label("Funcionalidad")
                .description("Pruebas automaticas de tu codigo.")
                .source(CriterionSource.DETERMINISTIC)
                .weight(new BigDecimal("70"))
                .effectiveWeight(new BigDecimal("70"))
                .notApplicable(false)
                .minimum(new BigDecimal("60"))
                .minimumMet(true)
                .score(new BigDecimal("80"))
                .contribution(new BigDecimal("56.00"))
                .feedback("7 de 14 casos")
                .createdAt(LocalDateTime.now())
                .build();
    }

    private static AttemptCriterionScoreEntity criterion(String criterionId, String label, String weight,
            String score, String contribution) {
        return AttemptCriterionScoreEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .criterionId(criterionId)
                .label(label)
                .weight(new BigDecimal(weight))
                .score(new BigDecimal(score))
                .contribution(new BigDecimal(contribution))
                .createdAt(LocalDateTime.now())
                .build();
    }
}

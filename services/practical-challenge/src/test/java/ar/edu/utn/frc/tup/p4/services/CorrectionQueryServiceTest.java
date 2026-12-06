package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.FailedCriterionResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class CorrectionQueryServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private static final String STUDENT_ID = "student-1";

    private static final String CHALLENGE_VERSION_SHA = "abc123";

    private static final String COHORT = "cohort-1";

    private AttemptJpaRepository attemptRepository;

    private EngineCorrectionJpaRepository correctionRepository;

    private CorrectionDimensionJpaRepository dimensionRepository;

    private TeachingCourseAccessPolicy teachingAccess;

    private AttemptReadAccessPolicy accessPolicy;
    private LlmGradingFeedbackService gradingFeedback;

    private CorrectionQueryService service;

    private TeachingMembershipPort teachingMemberships;

    private AttemptEntity attempt;

    private EngineCorrectionEntity correction;
    private AttemptGradeAdjustmentService gradeAdjustments;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptJpaRepository.class);
        correctionRepository = mock(EngineCorrectionJpaRepository.class);
        dimensionRepository = mock(CorrectionDimensionJpaRepository.class);
        teachingAccess = mock(TeachingCourseAccessPolicy.class);
        teachingMemberships = mock(TeachingMembershipPort.class);
        gradingFeedback = mock(LlmGradingFeedbackService.class);
        gradeAdjustments = mock(AttemptGradeAdjustmentService.class);
        accessPolicy = new AttemptReadAccessPolicy(teachingAccess);
        service = new CorrectionQueryService(attemptRepository, correctionRepository, dimensionRepository,
                new EngineCorrectionMapper(), mock(CorrectionRubricMapper.class),
                accessPolicy,
                mock(ar.edu.utn.frc.tup.p4.workspace.application.SubmissionReadPolicy.class), gradingFeedback,
                gradeAdjustments, new ChallengeAccessPolicy(new RequestTeachingMemberships(teachingMemberships)),
                new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry());

        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .userCreatorId("teacher-1")
                .versionCommitSha(CHALLENGE_VERSION_SHA)
                .build();
        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(challenge)
                .repositoryUrl("https://git.test/org/student-repository")
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .courseCohortId(COHORT)
                .build();
        correction = EngineCorrectionEntity.builder()
                .id(UUID.randomUUID())
                .attempt(attempt)
                .status(EngineCorrectionStatus.COMPLETED)
                .quality(new BigDecimal("90.00"))
                .suggestedVerdict("PASSED")
                .creationDatetime(Instant.now())
                .build();

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(correctionRepository.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(
                ATTEMPT_ID, EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(correction));
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of());
    }

    @Test
    void sandboxEvidenceIsNotAnAcademicResultForStudentsMotorOrDirectIdReads() {
        correction.markEvidenceOnly();
        when(correctionRepository.findFirstByAttemptIdOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.of(correction));
        when(correctionRepository.findByIdAndAttemptId(correction.getId(), ATTEMPT_ID))
                .thenReturn(Optional.of(correction));
        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false))
                .isInstanceOf(CorrectionNotFoundException.class);
        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "motor-ms", false, true))
                .isInstanceOf(CorrectionNotFoundException.class);
        assertThatThrownBy(() -> service.findById(ATTEMPT_ID, correction.getId(), STUDENT_ID, true, false))
                .isInstanceOf(CorrectionNotFoundException.class);
        assertThatThrownBy(() -> service.summary(ATTEMPT_ID, STUDENT_ID, true, false, "en"))
                .isInstanceOf(CorrectionNotFoundException.class);
    }

    @Test
    void theMotorReadsRevisionOneWithTheCorrectionQualityWhenNoAdjustmentExists() {
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.empty());

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getGradeRevision()).isEqualTo(1);
        assertThat(response.getFinalQuality()).isEqualByComparingTo("90.00");
        assertThat(response.getQuality()).isEqualByComparingTo("90.00");
    }

    @Test
    void aFinalCorrectionWithoutQualityCountsAsZeroInTheGradeRevisionAndKeepsItsQualityNull() {
        EngineCorrectionEntity noCompile = EngineCorrectionEntity.builder()
                .id(UUID.randomUUID())
                .attempt(attempt)
                .status(EngineCorrectionStatus.NO_COMPILE)
                .quality(null)
                .suggestedVerdict("NOT_PASSED")
                .creationDatetime(Instant.now())
                .build();
        when(correctionRepository.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(
                ATTEMPT_ID, EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(noCompile));
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.empty());

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getGradeRevision()).isEqualTo(1);
        assertThat(response.getFinalQuality()).isEqualByComparingTo("0.00");
        assertThat(response.getFinalQuality().scale()).isEqualTo(2);
        assertThat(response.getQuality()).isNull();
    }

    @Test
    void aPendingCorrectionWithoutQualityStaysWithoutFinalQuality() {
        EngineCorrectionEntity pending = EngineCorrectionEntity.builder()
                .id(UUID.randomUUID())
                .attempt(attempt)
                .status(EngineCorrectionStatus.PARTIAL)
                .quality(null)
                .creationDatetime(Instant.now())
                .build();
        when(correctionRepository.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(
                ATTEMPT_ID, EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
        when(correctionRepository.findFirstByAttemptIdOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.of(pending));
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.empty());

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getStatus()).isEqualTo(EngineResultStatus.PARTIAL_PENDING);
        assertThat(response.getFinalQuality()).isNull();
        assertThat(response.getQuality()).isNull();
    }

    @Test
    void theMotorReadsTheNewestAdjustmentGradeAndItsRevision() {
        GradeAdjustment adjustment = new GradeAdjustment(UUID.randomUUID(), ATTEMPT_ID, 2,
                new BigDecimal("90.00"), new BigDecimal("80.00"), "Missing semicolon.", "teacher-1", Instant.now(),
                correction.getId(), null, GradeAdjustmentOrigin.MANUAL, null, false);
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.of(adjustment));

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getGradeRevision()).isEqualTo(2);
        assertThat(response.getFinalQuality()).isEqualByComparingTo("80.00");
        assertThat(response.getQuality()).isEqualByComparingTo("90.00");
    }

    @Test
    void theOwningStudentDoesNotReceiveTheGradeRevisionEvenWithAnAdjustment() {
        GradeAdjustment adjustment = new GradeAdjustment(UUID.randomUUID(), ATTEMPT_ID, 2,
                new BigDecimal("90.00"), new BigDecimal("80.00"), "Missing semicolon.", "teacher-1", Instant.now(),
                correction.getId(), null, GradeAdjustmentOrigin.MANUAL, null, false);
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.of(adjustment));

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(response.getGradeRevision()).isNull();
        assertThat(response.getFinalQuality()).isNull();
        assertThat(response.getQuality()).isEqualByComparingTo("90.00");
        verify(gradeAdjustments, never()).latest(ATTEMPT_ID);
    }

    @Test
    void anAssignedProfessorReadsTheAdjustedGradeRevision() {
        GradeAdjustment adjustment = new GradeAdjustment(UUID.randomUUID(), ATTEMPT_ID, 2,
                new BigDecimal("90.00"), new BigDecimal("80.00"), "Missing semicolon.", "teacher-1", Instant.now(),
                correction.getId(), null, GradeAdjustmentOrigin.MANUAL, null, false);
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.of(adjustment));
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(true);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "other-professor", false, false);

        assertThat(response.getGradeRevision()).isEqualTo(2);
        assertThat(response.getFinalQuality()).isEqualByComparingTo("80.00");
        assertThat(response.getQuality()).isEqualByComparingTo("90.00");
        assertThat(response.getAuditId()).isEqualTo(adjustment.adjustmentId());
        assertThat(response.getReasonForAdjustment()).isEqualTo("Missing semicolon.");
        assertThat(response.getPerformedByUserId()).isEqualTo("teacher-1");
        assertThat(response.getRectifiedAt()).isEqualTo(adjustment.confirmedAt());
    }

    @Test
    void withoutAnAdjustmentTheMotorReadsNoAudit() {
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.empty());
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(true);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "other-professor", false, false);

        assertThat(response.getAuditId()).isNull();
        assertThat(response.getReasonForAdjustment()).isNull();
        assertThat(response.getPerformedByUserId()).isNull();
        assertThat(response.getRectifiedAt()).isNull();
    }

    @Test
    void theGradeRevisionIsNotFilledOutsideTheLatestCorrectionRead() {
        when(correctionRepository.findByIdAndAttemptId(correction.getId(), ATTEMPT_ID)).thenReturn(Optional.of(correction));

        CorrectionResponse response = service.findById(ATTEMPT_ID, correction.getId(), "motor-ms", false, true);

        assertThat(response.getGradeRevision()).isNull();
        assertThat(response.getFinalQuality()).isNull();
        verify(gradeAdjustments, never()).latest(ATTEMPT_ID);
    }

    @Test
    void theMotorAndAProfessorReadTheSameNewestAdjustment() {
        GradeAdjustment newest = new GradeAdjustment(UUID.randomUUID(), ATTEMPT_ID, 3,
                new BigDecimal("80.00"), new BigDecimal("85.00"), "Second look.", "teacher-1", Instant.now(),
                correction.getId(), null, GradeAdjustmentOrigin.MANUAL, null, false);
        when(gradeAdjustments.latest(ATTEMPT_ID)).thenReturn(Optional.of(newest));
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(true);

        CorrectionResponse motor = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);
        CorrectionResponse professor = service.findLatest(ATTEMPT_ID, "other-professor", false, false);

        assertThat(motor.getGradeRevision()).isEqualTo(3);
        assertThat(motor.getFinalQuality()).isEqualByComparingTo("85.00");
        assertThat(motor.getAuditId()).isEqualTo(newest.adjustmentId());
        assertThat(professor.getGradeRevision()).isEqualTo(3);
        assertThat(professor.getFinalQuality()).isEqualByComparingTo("85.00");
        assertThat(professor.getAuditId()).isEqualTo(newest.adjustmentId());
    }

    @Test
    void theMotorRecoversTheAnnouncedGradeAndNotANewerCorrection() {
        EngineCorrectionEntity first = correctionOf(EngineCorrectionStatus.COMPLETED, new BigDecimal("60.00"));
        when(correctionRepository.findByIdAndAttemptId(first.getId(), ATTEMPT_ID)).thenReturn(Optional.of(first));
        when(gradeAdjustments.announced(ATTEMPT_ID))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("60.00"), first.getId(), "COMPLETED", null)));
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(true);

        CorrectionResponse motor = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);
        CorrectionResponse professor = service.findLatest(ATTEMPT_ID, "other-professor", false, false);

        assertThat(motor.getStatus()).isEqualTo(EngineResultStatus.COMPLETED);
        assertThat(motor.getQuality()).isEqualByComparingTo("60.00");
        assertThat(motor.getCorrectionId()).isEqualTo(first.getId());
        assertThat(motor.getFinalQuality()).isEqualByComparingTo("60.00");
        assertThat(professor.getQuality()).isEqualByComparingTo("90.00");
        assertThat(professor.getCorrectionId()).isEqualTo(correction.getId());
    }

    @Test
    void anAnnouncedNoCompileReachesTheMotorWithoutQualityEvenAfterAGradedCorrection() {
        EngineCorrectionEntity first = correctionOf(EngineCorrectionStatus.NO_COMPILE, null);
        when(correctionRepository.findByIdAndAttemptId(first.getId(), ATTEMPT_ID)).thenReturn(Optional.of(first));
        when(gradeAdjustments.announced(ATTEMPT_ID))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("0.00"), first.getId(), "NO_COMPILE", null)));

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getStatus()).isEqualTo(EngineResultStatus.NO_COMPILE);
        assertThat(response.getQuality()).isNull();
        assertThat(response.getCorrectionId()).isEqualTo(first.getId());
        assertThat(response.getFinalQuality()).isEqualByComparingTo("0.00");
    }

    @Test
    void anAnnouncedGradeWithoutCorrectionRowKeepsTheCurrentAnswerWithTheAnnouncedGrade() {
        when(gradeAdjustments.announced(ATTEMPT_ID))
                .thenReturn(Optional.of(new PublishedGrade(new BigDecimal("75.00"), null, "COMPLETED", null)));

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getStatus()).isEqualTo(EngineResultStatus.COMPLETED);
        assertThat(response.getQuality()).isEqualByComparingTo("75.00");
        assertThat(response.getCorrectionId()).isEqualTo(correction.getId());
    }

    private EngineCorrectionEntity correctionOf(EngineCorrectionStatus status, BigDecimal quality) {
        return EngineCorrectionEntity.builder()
                .id(UUID.randomUUID())
                .attempt(attempt)
                .status(status)
                .quality(quality)
                .suggestedVerdict("NOT_PASSED")
                .creationDatetime(Instant.now().minusSeconds(60))
                .build();
    }

    @Test
    void aServiceCallerReadsAnyAttemptAndSeesTheChallengeVersion() {
        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getAttemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.getChallengeVersionSha()).isEqualTo(CHALLENGE_VERSION_SHA);
        assertThat(response.getCorrectionId()).isEqualTo(correction.getId());
        assertThat(response.getChallengeId()).isEqualTo("challenge-1");
        assertThat(response.getVariantId()).isEqualTo("challenge-1");
    }

    @Test
    void anAttemptDrawnToAVariantReportsThePoolIdAndTheVariantRow() {
        PracticalChallengeEntity variant = PracticalChallengeEntity.builder()
                .id("variant-1")
                .challengeId("challenge-1")
                .userCreatorId("teacher-1")
                .versionCommitSha(CHALLENGE_VERSION_SHA)
                .build();
        AttemptEntity variantAttempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(variant)
                .repositoryUrl("https://git.test/org/student-repository")
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .courseCohortId(COHORT)
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(variantAttempt));

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "motor-ms", false, true);

        assertThat(response.getChallengeId()).isEqualTo("challenge-1");
        assertThat(response.getVariantId()).isEqualTo("variant-1");
    }

    @Test
    void summaryUsesTheSelectedCorrectionAndOwnershipPolicy() {
        var result = service.summary(ATTEMPT_ID, STUDENT_ID, true, false, "en");
        assertThat(result.correctionId()).isEqualTo(correction.getId());
        assertThat(result.quality()).isEqualTo(new BigDecimal("90.00"));
        assertThat(result.summaryItems()).isEmpty();
        assertThat(result.reviewAvailable()).isTrue();
        assertThatThrownBy(() -> service.summary(ATTEMPT_ID, "other", true, false, "es"))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void explicitCorrectionIsScopedToTheAuthorizedAttempt() {
        when(correctionRepository.findByIdAndAttemptId(correction.getId(), ATTEMPT_ID))
                .thenReturn(Optional.of(correction));
        assertThat(service.findById(ATTEMPT_ID, correction.getId(), STUDENT_ID, true, false).getCorrectionId())
                .isEqualTo(correction.getId());
        assertThatThrownBy(() -> service.findById(ATTEMPT_ID, UUID.randomUUID(), STUDENT_ID, true, false))
                .isInstanceOf(CorrectionNotFoundException.class);
        assertThatThrownBy(() -> service.findById(ATTEMPT_ID, correction.getId(), "other", true, false))
                .isInstanceOf(AttemptNotFoundException.class);
        assertThat(service.findById(ATTEMPT_ID, correction.getId(), "motor-ms", false, true).getCorrectionId())
                .isEqualTo(correction.getId());
    }

    /**
     * {@code student} and {@code serviceCaller} are mutually exclusive by construction: {@link
     * ar.edu.utn.frc.tup.p4.config.CallerRoles#isStudentOnly} and {@link
     * ar.edu.utn.frc.tup.p4.config.CallerRoles#isMs} are derived from the {@code user}/{@code
     * service} principal types {@link ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter} grants
     * from, which never overlap, so the real controller can never pass {@code true} for both.
     * {@link CorrectionQueryService#findLatest} therefore does not defend against that
     * contradictory combination directly reaching it (unlike the controller-shaped calls the
     * other tests here use): passing it anyway is simply read as an ordinary, ownership-checked
     * student call.
     */
    @Test
    void aContradictoryStudentAndServiceCallerCombinationIsNotDefendedAgainst() {
        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "motor-ms", true, true))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void aStudentCallerThatDoesNotOwnTheAttemptIsNotFound() {
        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "someone-else", true, false))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void missingAndForeignAttemptsUseTheSharedNotFoundWhenMultiOrgIsActive() {
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        ResourceNotFoundException sharedNotFound = new ResourceNotFoundException();
        when(organizationAccess.missingResource(any())).thenReturn(sharedNotFound);
        doThrow(sharedNotFound).when(organizationAccess).requireAttempt(attempt);
        accessPolicy.setOrganizationAccess(organizationAccess);

        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.empty());
        Throwable missing = catchThrowable(() -> service.authorizedAttempt(ATTEMPT_ID, STUDENT_ID, true, false));
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        Throwable foreign = catchThrowable(() -> service.authorizedAttempt(ATTEMPT_ID, STUDENT_ID, true, false));

        assertThat(missing).isInstanceOf(ResourceNotFoundException.class);
        assertThat(foreign).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theOwningStudentDoesNotSeeTheChallengeVersion() {
        CorrectionResponse response = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(response.getChallengeVersionSha()).isNull();
    }

    @Test
    void anAssignedProfessorWhoIsNotTheCreatorDoesNotSeeTheChallengeVersion() {
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(true);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "other-professor", false, false);

        assertThat(response.getChallengeVersionSha()).isNull();
    }

    @Test
    void aProfessorOfAnotherCourseIsDenied() {
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(false);

        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "other-professor", false, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void aProfessorIsDeniedWhenTheAttemptHasNoCohort() {
        AttemptEntity legacy = AttemptEntity.builder().id(ATTEMPT_ID)
                .practicalChallenge(attempt.getPracticalChallenge()).studentId(STUDENT_ID).build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(legacy));

        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "other-professor", false, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        verify(teachingAccess).isActiveTeacherOf("other-professor", null);
    }

    @Test
    void theCreatorProfessorSeesTheChallengeVersion() {
        when(teachingAccess.isActiveTeacherOf("teacher-1", COHORT)).thenReturn(true);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "teacher-1", false, false);

        assertThat(response.getChallengeVersionSha()).isEqualTo(CHALLENGE_VERSION_SHA);
    }

    @Test
    void aCoProfessorOfTheCohortSeesTheChallengeVersionOfACohortChallenge() {
        useCohortChallenge();
        grantCohortRole("co-teacher", TeachingMembershipPort.TeachingRole.PROFESSOR);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "co-teacher", false, false);

        assertThat(response.getChallengeVersionSha()).isEqualTo(CHALLENGE_VERSION_SHA);
    }

    @Test
    void aGestorOfTheCohortSeesTheChallengeVersionOfACohortChallenge() {
        useCohortChallenge();
        grantCohortRole("gestor", TeachingMembershipPort.TeachingRole.GESTOR);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "gestor", false, false);

        assertThat(response.getChallengeVersionSha()).isEqualTo(CHALLENGE_VERSION_SHA);
    }

    @Test
    void aReadOnlyTeacherOfTheCohortReadsTheCorrectionWithoutTheChallengeVersion() {
        useCohortChallenge();
        grantCohortRole("read-only-teacher", TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "read-only-teacher", false, false);

        assertThat(response.getCorrectionId()).isEqualTo(correction.getId());
        assertThat(response.getChallengeVersionSha()).isNull();
    }

    @Test
    void theCreatorOfACohortChallengeWithoutACohortRoleDoesNotSeeTheChallengeVersion() {
        useCohortChallenge();
        when(teachingAccess.isActiveTeacherOf("teacher-1", COHORT)).thenReturn(true);
        when(teachingMemberships.teachingMembershipOf(COHORT, "teacher-1")).thenReturn(Optional.empty());

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, "teacher-1", false, false);

        assertThat(response.getChallengeVersionSha()).isNull();
    }

    @Test
    void aStudentNeverSeesTheChallengeVersionAndTheCohortIsNotLookedUp() {
        useCohortChallenge();

        CorrectionResponse response = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(response.getChallengeVersionSha()).isNull();
        verifyNoInteractions(teachingMemberships);
    }

    @Test
    void theCohortRoleDecidesTheChallengeVersionOfPublishedFeedback() {
        useCohortChallenge();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedFeedback()));
        grantCohortRole("co-teacher", TeachingMembershipPort.TeachingRole.PROFESSOR);
        grantCohortRole("read-only-teacher", TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);

        assertThat(service.findLatest(ATTEMPT_ID, "co-teacher", false, false).getChallengeVersionSha())
                .isEqualTo(CHALLENGE_VERSION_SHA);
        assertThat(service.findLatest(ATTEMPT_ID, "read-only-teacher", false, false).getChallengeVersionSha())
                .isNull();
        assertThat(service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getChallengeVersionSha()).isNull();
    }

    private void useCohortChallenge() {
        PracticalChallengeEntity cohortChallenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .userCreatorId("teacher-1")
                .courseCohortId(COHORT)
                .versionCommitSha(CHALLENGE_VERSION_SHA)
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(cohortChallenge)
                .repositoryUrl("https://git.test/org/student-repository")
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .courseCohortId(COHORT)
                .build()));
    }

    private void grantCohortRole(String userId, TeachingMembershipPort.TeachingRole role) {
        when(teachingAccess.isActiveTeacherOf(userId, COHORT)).thenReturn(true);
        when(teachingMemberships.teachingMembershipOf(COHORT, userId))
                .thenReturn(Optional.of(new TeachingMembershipPort.TeachingMembership(COHORT, userId, role)));
    }

    @Test
    void throwsWhenTheAttemptHasNoCorrection() {
        when(teachingAccess.isActiveTeacherOf("teacher-1", COHORT)).thenReturn(true);
        when(correctionRepository.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(
                ATTEMPT_ID, EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());
        when(correctionRepository.findFirstByAttemptIdOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "teacher-1", false, false))
                .isInstanceOf(CorrectionNotFoundException.class);
    }

    @Test
    void publishedLlmFeedbackIsReadableWithoutAnInternalCorrectionAndDoesNotInventTechnicalMeasurements() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getCorrectionId()).isEqualTo(publication.feedbackId());
        assertThat(result.getStatus()).isEqualTo(ar.edu.utn.frc.tup.p4.engine.EngineResultStatus.COMPLETED);
        assertThat(result.getQuality()).isNull();
        assertThat(result.getVerdict()).isNull();
        assertThat(result.getProfileVersion()).isNull();
        assertThat(result.getEngineVersion()).isNull();
        assertThat(result.getRubric()).isNull();
        assertThat(result.getDimensions()).isEmpty();
        assertThat(result.getFeedback()).containsExactly(publication.content().summary());
        assertThat(result.getGradingFeedback().grade()).isEqualByComparingTo("62.00");
        assertThat(result.getGradingFeedback().revision()).isEqualTo(2);
        assertThat(result.getGradingFeedback().teacherModified()).isTrue();
        verify(correctionRepository).findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(ATTEMPT_ID);
        verifyNoInteractions(dimensionRepository);
    }

    @Test
    void publishedGradeSummaryIsBoundedAndDoesNotMisrepresentLlmTextAsLocalizedStaticEvidence() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));

        var result = service.summary(ATTEMPT_ID, STUDENT_ID, true, false, "es");

        assertThat(result.correctionId()).isEqualTo(publication.feedbackId());
        assertThat(result.quality()).isNull();
        assertThat(result.summaryItems()).isEmpty();
        assertThat(result.feedbackAvailable()).isTrue();
        assertThat(result.reviewAvailable()).isTrue();
        assertThat(result.gradingFeedback().summary()).isEqualTo("Published teacher guidance");
        assertThat(result.gradingFeedback().criterionCount()).isEqualTo(1);
        assertThat(result.gradingFeedback().commentCount()).isEqualTo(1);
        verify(correctionRepository).findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(ATTEMPT_ID);
        verifyNoInteractions(dimensionRepository);
    }

    @Test
    void correctionDetailAndSummaryExplainTheFailedMinimumThatOverridesTheGrade() {
        var base = publishedFeedback();
        var plan = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(UUID.randomUUID(),
                new BigDecimal("83.00"), false, List.of("student_tests"), List.of(
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult("student_tests", null,
                                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                                new BigDecimal("100.00"), new BigDecimal("100.00"), false, 1,
                                new BigDecimal("50.00"), new BigDecimal("33.33"), new BigDecimal("33.33"),
                                new BigDecimal("33.33"), null, null, null, null, null, false, null)), null);
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(
                new LlmGradingFeedbackService.Published(base.feedbackId(), base.attemptId(), new BigDecimal("83.00"),
                        base.revision(), base.teacherModified(), base.publishedAt(), base.content(), plan)));

        var detail = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);
        var summary = service.summary(ATTEMPT_ID, STUDENT_ID, true, false, "en");

        var failedCriterion = new FailedCriterionResponse("student_tests", new BigDecimal("33.33"),
                new BigDecimal("50.00"));
        assertThat(detail.getQuality()).isEqualByComparingTo("83.00");
        assertThat(detail.getFailedCriteria()).containsExactly(failedCriterion);
        assertThat(summary.failedCriteria()).containsExactly(failedCriterion);
    }

    @Test
    void theCorrectionTellsTheTeacherWhichKeyGraded() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));
        var graded = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.GradedWith("ORGANIZATION", "qwen/qwen3.8-27b",
                "TEACHER_KEY_REJECTED");
        when(gradingFeedback.gradedWith(ATTEMPT_ID)).thenReturn(Optional.of(graded));
        when(teachingAccess.isActiveTeacherOf("other-professor", COHORT)).thenReturn(true);

        var result = service.findLatest(ATTEMPT_ID, "other-professor", false, false);

        assertThat(result.getGradedWith()).isEqualTo(graded);
    }

    @Test
    void theStudentViewNeverShowsTheCredential() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));
        when(gradingFeedback.gradedWith(ATTEMPT_ID)).thenReturn(Optional.of(
                new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.GradedWith("ORGANIZATION", "model", "NO_TEACHER_KEY")));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getGradedWith()).isNull();
    }

    @Test
    void publishedLlmFeedbackExposesTheDeterministicRefactoringEvidenceFromPractical() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));
        var evidence = EngineCorrectionEntity.builder()
                .id(UUID.randomUUID())
                .attempt(attempt)
                .evidenceOnly(true)
                .refactoringEvidence("{\"behavior\":{\"preserved\":true,\"tests_passed\":8,\"tests_total\":8},"
                        + "\"maintainability\":{\"improved\":true},\"policy_version\":1,\"tests_sha\":\"abc\"}")
                .build();
        when(correctionRepository.findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.of(evidence));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);
        var byId = service.findById(ATTEMPT_ID, publication.feedbackId(), STUDENT_ID, true, false);

        assertThat(result.getRefactoring()).isInstanceOf(Map.class);
        var refactoring = (Map<?, ?>) result.getRefactoring();
        assertThat(((Map<?, ?>) refactoring.get("behavior")).get("preserved")).isEqualTo(true);
        assertThat(((Map<?, ?>) refactoring.get("maintainability")).get("improved")).isEqualTo(true);
        assertThat(byId.getRefactoring()).isEqualTo(result.getRefactoring());
    }

    @Test
    void anOldComplexityRowReadsItsMetricsAndIssueCountFromTheStoredColumns() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("COMPLETED").subScore(70.0).weight(30.0)
                        .contribution(21.0).source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC)
                        .evidence("{\"findings\":[\"complexity finding\"]}")
                        .cyclomaticComplexity(4).maxNestingDepth(3).parseFailure(false).build()));

        var dimension = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions().get(0);

        assertThat(dimension.getEvidence()).isNotNull();
        assertThat(dimension.getEvidence().issueCount()).isEqualTo(1);
        assertThat(dimension.getEvidence().cyclomaticComplexity()).isEqualTo(4);
        assertThat(dimension.getEvidence().maxNestingDepth()).isEqualTo(3);
        assertThat(dimension.getEvidence().findings()).isNull();
        assertThat(dimension.getReason()).isNull();
    }

    @Test
    void anOldCleanStyleRowStillReportsZeroIssues() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("COMPLETED").subScore(100.0).weight(20.0)
                        .contribution(20.0).source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC)
                        .evidence("{}").parseFailure(false).build()));

        var dimension = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions().get(0);

        assertThat(dimension.getEvidence()).isNotNull();
        assertThat(dimension.getEvidence().issueCount()).isZero();
        assertThat(dimension.getEvidence().cyclomaticComplexity()).isNull();
    }

    @Test
    void anOldStyleRowThatDoesNotSaysItsIssueCountSendsNoEvidence() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("COMPLETED").subScore(80.0).weight(20.0)
                        .contribution(16.0).source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC)
                        .parseFailure(false).build()));

        var dimension = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions().get(0);

        assertThat(dimension.getEvidence()).isNull();
    }

    @Test
    void aLanguageWithoutAnalyzerExplainsBothStaticDimensionsTheSameWay() {
        attempt.freezeRequirements("statement", "SQL");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("NOT_APPLICABLE").weight(0.0).parseFailure(false).build(),
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("NOT_APPLICABLE").weight(0.0).parseFailure(false).build()));

        var dimensions = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions();

        assertThat(dimensions).extracting(dimension -> dimension.getReason()).containsOnly(
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.NO_STATIC_ANALYZER);
    }

    @Test
    void anUnavailableAnalysisReadsTheSameOnTheComplexityAndStyleRowsEvenWhenOnlyOneKeepsTheParseFlag() {
        attempt.freezeRequirements("statement", "CSHARP");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("NOT_APPLICABLE").weight(0.0).parseFailure(true).build(),
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("NOT_APPLICABLE").weight(0.0).parseFailure(false).build()));

        var dimensions = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions();

        assertThat(dimensions).extracting(dimension -> dimension.getReason()).containsOnly(
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
    }

    @Test
    void aSourceThatCouldNotBeParsedExplainsBothCompletedStaticDimensionsWithoutScore() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("COMPLETED").weight(30.0).parseFailure(true).build(),
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("COMPLETED").weight(20.0).parseFailure(false).build()));

        var dimensions = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions();

        assertThat(dimensions).extracting(dimension -> dimension.getReason()).containsOnly(
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.PARSE_FAILURE);
        assertThat(dimensions).extracting(dimension -> dimension.getEvidence()).containsOnlyNulls();
    }

    @Test
    void aStoredPartialParseNeverReadsAsCleanCodeOnTheStyleRowAndKeepsTheStoredFindings() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("COMPLETED").subScore(72.0).weight(30.0).contribution(21.6)
                        .source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC).evidence("{}")
                        .cyclomaticComplexity(3).maxNestingDepth(1).parseFailure(true).build(),
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("COMPLETED").subScore(100.0).weight(20.0).contribution(20.0)
                        .source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC).evidence("{}")
                        .parseFailure(false).build()));

        var dimensions = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions();

        // The flag lives on the complexity row, but the style row has to read it too: the sub score of 100 is
        // the score of the files that could be read, not a measurement of clean code.
        assertThat(dimensions).extracting(dimension -> dimension.getReason()).containsOnly(
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.PARSE_FAILURE);
        assertThat(dimensions).extracting(dimension -> dimension.getEvidence()).containsOnlyNulls();
    }

    @Test
    void aStoredPartialParseKeepsTheFindingsItStoredButClaimsNoCount() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("COMPLETED").subScore(72.0).weight(30.0).contribution(21.6)
                        .source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC).evidence("{}")
                        .parseFailure(true).build(),
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("COMPLETED").subScore(90.0).weight(20.0).contribution(18.0)
                        .source(ar.edu.utn.frc.tup.p4.enums.CorrectionSource.STATIC)
                        .evidence("{\"issues\":[{\"source\":\"STATIC\",\"category\":\"NAMING\","
                                + "\"severity\":\"WARNING\",\"dimension\":\"STYLE\",\"message\":\"bad name\"}]}")
                        .parseFailure(false).build()));

        var style = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions().stream()
                .filter(dimension -> dimension.getDimension() == ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.STYLE)
                .findFirst().orElseThrow();

        assertThat(style.getEvidence()).isNotNull();
        assertThat(style.getEvidence().issues()).hasSize(1);
        assertThat(style.getEvidence().issueCount()).isNull();
        assertThat(style.getReason()).isEqualTo(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.PARSE_FAILURE);
    }

    @Test
    void aNotApplicableStaticDimensionOfAnAnalyzableLanguageSaysTheAnalysisWasUnavailable() {
        attempt.freezeRequirements("statement", "JAVA");
        when(dimensionRepository.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("NOT_APPLICABLE").weight(0.0).parseFailure(false).build()));

        var dimension = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getDimensions().get(0);

        assertThat(dimension.getReason())
                .isEqualTo(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.STATIC_ANALYSIS_UNAVAILABLE);
    }

    private static ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result planResult(Boolean typeGateMet) {
        return new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(UUID.randomUUID(), new BigDecimal("95.00"), true,
                List.of(), List.of(), typeGateMet);
    }

    private static LlmGradingFeedbackService.Published publishedPlan(Boolean typeGateMet) {
        var base = publishedFeedback();
        return new LlmGradingFeedbackService.Published(base.feedbackId(), ATTEMPT_ID, BigDecimal.ZERO, 1, false,
                base.publishedAt(), base.content(), planResult(typeGateMet));
    }

    private void givenEvidenceItems(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem... items) {
        givenEvidenceItemsWithGate(null, items);
    }

    private void givenEvidenceItemsWithGate(Boolean typeGateMet,
            ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem... items) {
        var evidence = EngineCorrectionEntity.builder().id(UUID.randomUUID()).attempt(attempt).evidenceOnly(true)
                .feedbackItems(new EngineCorrectionMapper().feedbackItemsJson(List.of(items))).build();
        evidence.applyTypeGate(typeGateMet);
        when(correctionRepository.findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.of(evidence));
    }

    private static ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem item(String category, String message) {
        return ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem.general(
                ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource.CASE, category,
                ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity.ERROR,
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.CORRECTNESS, message);
    }

    @Test
    void aPublishedPlanWhoseMandatoryConditionFailedExplainsItWithTheSameSafeItemsAsAnyOtherAttempt() {
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedPlan(false)));
        givenEvidenceItems(item("BUG_FIX", "2 tests that passed with the original code fail now."),
                item("REFACTORING", "Behavior is not preserved."), item("STYLE", "Rename this variable."));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getFeedbackItems()).extracting(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem::category)
                .containsExactly("BUG_FIX", "REFACTORING");
        assertThat(result.getFeedback()).contains("Published teacher guidance",
                "2 tests that passed with the original code fail now.", "Behavior is not preserved.")
                .doesNotContain("Rename this variable.");
        assertThat(result.getFailedCriteria()).containsExactly(new FailedCriterionResponse(
                "challenge_type_gate", null, null));
    }

    @Test
    void aStandaloneLlmPublicationWhoseMandatoryConditionFailedExplainsItFromTheEvidenceCorrection() {
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedFeedback()));
        givenEvidenceItemsWithGate(false, item("BUG_FIX", "The bug is not fixed yet."),
                item("STYLE", "Rename this variable."));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getFeedbackItems()).extracting(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem::category)
                .containsExactly("BUG_FIX");
        assertThat(result.getFeedback()).contains("The bug is not fixed yet.").doesNotContain("Rename this variable.");
        assertThat(result.getRequiredMinimumsMet()).isFalse();
    }

    @Test
    void aPublishedPlanOfASubmissionWithoutChangesExplainsTheZeroWithTheNoChangesItem() {
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedPlan(false)));
        givenEvidenceItems(item("NO_CHANGES", "Nothing changed from the starting code."),
                item("STYLE", "Rename this variable."));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getFeedbackItems()).extracting(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem::category)
                .containsExactly("NO_CHANGES");
        assertThat(result.getFeedback()).contains("Nothing changed from the starting code.")
                .doesNotContain("Rename this variable.");
    }

    @Test
    void aStandaloneLlmPublicationOfASubmissionWithoutChangesExplainsTheZeroWithTheNoChangesItem() {
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedFeedback()));
        givenEvidenceItemsWithGate(false, item("NO_CHANGES", "Nothing changed from the starting code."),
                item("STYLE", "Rename this variable."));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getFeedbackItems()).extracting(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem::category)
                .containsExactly("NO_CHANGES");
        assertThat(result.getRequiredMinimumsMet()).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(booleans = true)
    void aStandaloneLlmPublicationWithoutAFailedConditionKeepsItsFeedbackAsItWas(Boolean typeGateMet) {
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedFeedback()));
        givenEvidenceItemsWithGate(typeGateMet, item("BUG_FIX", "The bug is not fixed yet."));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getFeedbackItems()).isEmpty();
        assertThat(result.getRequiredMinimumsMet()).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(booleans = true)
    void aPublishedPlanWithoutAFailedConditionKeepsItsFeedbackExactlyAsItWas(Boolean typeGateMet) {
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publishedPlan(typeGateMet)));
        givenEvidenceItems(item("BUG_FIX", "The bug is not fixed yet."));

        var result = service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false);

        assertThat(result.getFeedbackItems()).isEmpty();
        assertThat(result.getFeedback()).containsExactly("Published teacher guidance");
    }

    @Test
    void publishedLlmResultWinsLatestSelectionButAnExplicitInternalCorrectionRetainsItsOwnEvidence() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));
        when(correctionRepository.findByIdAndAttemptId(correction.getId(), ATTEMPT_ID))
                .thenReturn(Optional.of(correction));

        assertThat(service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getCorrectionId())
                .isEqualTo(publication.feedbackId());
        var historical = service.findById(ATTEMPT_ID, correction.getId(), STUDENT_ID, true, false);
        assertThat(historical.getQuality()).isEqualByComparingTo("90.00");
        assertThat(historical.getGradingFeedback()).isNull();
        assertThat(historical.getCorrectionId()).isEqualTo(correction.getId());
    }

    @Test
    void publishedFeedbackIdentityMustMatchTheAuthorizedAttemptAndRequestedCorrection() {
        var publication = publishedFeedback();
        when(gradingFeedback.publishedForAttempt(ATTEMPT_ID)).thenReturn(Optional.of(publication));

        assertThat(service.findById(ATTEMPT_ID, publication.feedbackId(), STUDENT_ID, true, false).getCorrectionId())
                .isEqualTo(publication.feedbackId());
        assertThatThrownBy(() -> service.findById(ATTEMPT_ID, UUID.randomUUID(), STUDENT_ID, true, false))
                .isInstanceOf(CorrectionNotFoundException.class);
    }

    @Test
    void authorizationAlwaysPrecedesPublishedFeedbackLookupOnEveryRead() {
        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "foreign", true, false))
                .isInstanceOf(AttemptNotFoundException.class);
        assertThatThrownBy(() -> service.summary(ATTEMPT_ID, "foreign", true, false, "en"))
                .isInstanceOf(AttemptNotFoundException.class);
        assertThatThrownBy(() -> service.findById(ATTEMPT_ID, UUID.randomUUID(), "foreign", true, false))
                .isInstanceOf(AttemptNotFoundException.class);
        assertThatThrownBy(() -> service.findLatest(ATTEMPT_ID, "unassigned", false, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        verifyNoInteractions(gradingFeedback);
    }

    private static LlmGradingFeedbackService.Published publishedFeedback() {
        var content = new GradingFeedbackContent("Published teacher guidance", List.of(
                new GradingFeedbackContent.CriterionFeedback("code_quality", "Review the responsibility")), List.of(
                new GradingFeedbackContent.Comment(UUID.randomUUID(), new GradingCodeComment("code_quality",
                        "Main.java", 1, 1, "Review this name"))));
        return new LlmGradingFeedbackService.Published(UUID.randomUUID(), ATTEMPT_ID, new BigDecimal("62.00"),
                2, true, Instant.parse("2026-10-21T12:00:00Z"), content);
    }
}

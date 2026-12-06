package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.mockito.InOrder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

/** Unit tests for the professor manual grading use case (G09-HU40). */
class ManualGradingServiceTest {

    private final StreakService streakService = mock(StreakService.class);
    private AttemptRepository attemptRepository;
    private AttemptResultRepository resultRepository;
    private ChallengeVersionRepository versionRepository;
    private ChallengeRepository challengeRepository;
    private AttemptClosureOutbox closureOutbox;
    private ProgressProjectionService progressService;
    private RewardSnapshotReader snapshotReader;
    private CourseAccessClient courseAccess;
    private AttemptRewardFinalizer aiFinalizer;
    private AttemptExperienceBreakdownStore experienceBreakdowns;
    private ManualGradingService gradingService;

    private static final AttemptRewardParametersSnapshot SNAPSHOT = new AttemptRewardParametersSnapshot(
            Map.of("easy", 100, "medium", 250, "hard", 500),
            Map.of("low", 10, "medium", 20, "high", 30),
            15, 20,
            Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1,
                    "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
            Map.of("mandatory", 100, "optional", 50),
            3, 0L, null, null);

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptRepository.class);
        resultRepository = mock(AttemptResultRepository.class);
        versionRepository = mock(ChallengeVersionRepository.class);
        challengeRepository = mock(ChallengeRepository.class);
        closureOutbox = mock(AttemptClosureOutbox.class);
        progressService = mock(ProgressProjectionService.class);
        snapshotReader = mock(RewardSnapshotReader.class);
        courseAccess = mock(CourseAccessClient.class);
        aiFinalizer = mock(AttemptRewardFinalizer.class);
        experienceBreakdowns = mock(AttemptExperienceBreakdownStore.class);
        when(aiFinalizer.resolveAiInput(any(), any())).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.UNANNOUNCED, null));

        when(snapshotReader.decode(any())).thenReturn(SNAPSHOT);
        when(resultRepository.findFirstByAttemptId(any())).thenReturn(Optional.empty());
        when(courseAccess.isEditorOf(any(), any(), any())).thenReturn(true);
        when(streakService.evaluateAndClaim(any(), any())).thenReturn(StreakRewards.none());

        gradingService = new ManualGradingService(
                attemptRepository, resultRepository, versionRepository, challengeRepository,
                closureOutbox, progressService, new AttemptOutcomeCalculator(new AttemptRewardRules()),
                snapshotReader, courseAccess,
                aiFinalizer, experienceBreakdowns, streakService,
                new AttemptAiWaitProperties(true),
                new AttemptRewardEligibility(attemptRepository, mock(StreakScopeLock.class)));
    }

    @ParameterizedTest
    @EnumSource(value = GradingMode.class, names = {"MANUAL", "MIXED"})
    void latePenaltyAppliesToTheProfessorGradeBeforeVerdictAndRewards(GradingMode mode) {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 10, 12, 0);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .status(mode == GradingMode.MIXED ? AttemptStatus.PENDING_MANUAL : AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL).submittedAt(dueDate.plusMinutes(1)).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId).gradingMode(mode)
                .difficulty(ChallengeDifficulty.MEDIUM).approvalThreshold(60)
                .dueDate(dueDate).latePolicy(LatePolicy.ACCEPT_WITH_PENALTY).latePenaltyPercent(50).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        if (mode == GradingMode.MIXED) {
            when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(
                    AttemptResultEntity.builder().attemptId(attemptId).score(new BigDecimal("40")).build()));
            when(resultRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        } else {
            when(resultRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        }

        gradingService.grade(challengeId, attemptId, new BigDecimal("80"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), result.capture());
        assertThat(result.getValue().getScore()).isEqualByComparingTo("40");
        assertThat(result.getValue().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(attempt.getExperience()).isZero();
    }

    @Test
    void gradesPureManualAttemptFromSubmittedStatus() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MANUAL).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("75.00"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("50.00");
        assertThat(attempt.getExperience()).isEqualTo(188);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
        verify(closureOutbox, never()).recordStatusChange(any(), any());
        verify(progressService).updateOnAttemptClosed(any(), any(), any(), any());

        ArgumentCaptor<ExperienceBreakdown> captor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns).replace(eq(attemptId), captor.capture());
        ExperienceBreakdown breakdown = captor.getValue();
        // Golden: 250 * 75% = 187.5, rounded HALF_UP to 188 with no AI or item adjustment.
        assertThat(breakdown.total()).isEqualTo(188);
        assertThat(breakdown.rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("188.00")));
        assertThat(breakdown.modifiers()).isEmpty();
    }

    @Test
    void gradesMixedAttemptFromPendingManualStatusOverridingPreliminaryResult() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.PENDING_MANUAL).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MIXED).build();

        AttemptResultEntity preliminary = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId)
                .score(new BigDecimal("55")).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(preliminary));
        when(resultRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("80.00"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(preliminary.getScore()).isEqualByComparingTo("80");
        verify(resultRepository).save(preliminary);
        verify(resultRepository, never()).saveAndFlush(any());
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
        verify(closureOutbox, never()).recordStatusChange(any(), any());
    }

    @Test
    void rejectsGradeWhenChallengeIdDoesNotMatchAttempt() {
        UUID attemptId = UUID.randomUUID();
        UUID realChallengeId = UUID.randomUUID();
        UUID wrongChallengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(realChallengeId).challengeVersionId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> gradingService.grade(wrongChallengeId, attemptId, new BigDecimal("70"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void rejectsGradeForCompletedAttempt() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(UUID.randomUUID())
                .status(AttemptStatus.COMPLETED).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(any())).thenReturn(Optional.of(
                ChallengeVersionEntity.builder().gradingMode(GradingMode.MANUAL).build()));

        assertThatThrownBy(() -> gradingService.grade(challengeId, attemptId, new BigDecimal("70"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    @Test
    void rejectsGradeForAutomaticGradingMode() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .status(AttemptStatus.SUBMITTED).build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).gradingMode(GradingMode.AUTOMATIC).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));

        assertThatThrownBy(() -> gradingService.grade(challengeId, attemptId, new BigDecimal("70"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("automatic grading");
    }

    @Test
    void allowsGradeForMixedModeOncePendingManual() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .status(AttemptStatus.PENDING_MANUAL).build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).gradingMode(GradingMode.MIXED).build();

        AttemptResultEntity preliminary = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId)
                .score(new BigDecimal("50")).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(preliminary));
        when(resultRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("70"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(preliminary.getScore()).isEqualByComparingTo("70");
    }

    @Test
    void rejectsGradeForTheoreticalChallengeGradedByTeoricos() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(courseId)
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(challengeRepository.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);

        assertThatThrownBy(() -> gradingService.grade(
                challengeId, attemptId, new BigDecimal("75.00"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("graded by Teoricos");

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verifyNoInteractions(courseAccess);
        verify(attemptRepository, never()).save(any());
        verify(resultRepository, never()).save(any());
        verify(resultRepository, never()).saveAndFlush(any());
        verifyNoInteractions(closureOutbox, progressService);
    }

    @Test
    void failingGradeAwardsNoCoinsOrExperience() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MANUAL).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("55.00"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(attempt.getExperience()).isEqualTo(0);
    }

    // ---- course authorization -------------------------------------------------------------------------------

    @Test
    void aProfessorAssignedToTheAttemptsCourseGradesAfterTheCourseCheck() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);

        gradingService.grade(f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION);

        verify(courseAccess).isEditorOf(f.professorId, f.courseId, TestOrganizations.TEST_ORGANIZATION);
        assertThat(f.attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void aProfessorAssignedToAnotherCourseCannotGradeAndNothingIsWritten() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);
        when(courseAccess.isEditorOf(f.professorId, f.courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(CourseAccessDeniedException.class);

        assertNothingWritten(f);
    }

    @Test
    void aReadOnlyTeachingAssignmentCannotGrade() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);
        when(courseAccess.belongsToProfessor(f.professorId, f.courseId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);
        when(courseAccess.isEditorOf(f.professorId, f.courseId, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(false);

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false,
                TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(CourseAccessDeniedException.class);

        assertNothingWritten(f);
    }

    @Test
    void anUnavailableCourseServiceDeniesTheGradeAndNothingIsWritten() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);
        when(courseAccess.isEditorOf(any(), any(), any())).thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);

        assertNothingWritten(f);
    }

    @Test
    void anAdminGradesAnyCourseWithoutTheAssignmentCheck() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);

        gradingService.grade(f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, true, TestOrganizations.TEST_ORGANIZATION);

        verifyNoInteractions(courseAccess);
        assertThat(f.attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
    }

    // ---- grading mode and attempt state ---------------------------------------------------------------------

    @Test
    void aManualAttemptIsAlsoGradedAfterTheCorrectorCallbackMovedItToPendingManual() {
        Fixture f = fixture(AttemptStatus.PENDING_MANUAL, GradingMode.MANUAL, null);

        gradingService.grade(f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(f.attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void aManualGradeMustNotCloseAnAttemptAwaitingFinalization() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);
        f.attempt.setFinalizationPending(true);

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("cannot receive a manual grade");

        assertThat(f.attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertNothingWritten(f);
    }

    @Test
    void aMixedAttemptCannotBeGradedBeforeItsCorrectorAnswered() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MIXED, null);

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("wait for its corrector");

        assertNothingWritten(f);
    }

    @Test
    void aMixedAttemptInPendingManualWithoutAPreliminaryResultCannotBeGraded() {
        Fixture f = fixture(AttemptStatus.PENDING_MANUAL, GradingMode.MIXED, null);
        when(resultRepository.findFirstByAttemptId(f.attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("75"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("wait for its corrector");

        assertNothingWritten(f);
    }

    // ---- pinned score scale ---------------------------------------------------------------------------------

    @Test
    void aScoreAboveTheDefaultMaximumIsRejectedBeforeAnythingIsWritten() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);

        assertThatThrownBy(() -> gradingService.grade(
                f.challengeId, f.attemptId, new BigDecimal("100.01"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("maximum of 100");

        assertNothingWritten(f);
    }

    @Test
    void theMaximumScoreItselfIsAccepted() {
        Fixture f = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, null);

        gradingService.grade(f.challengeId, f.attemptId, new BigDecimal("100"), f.professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(f.attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
    }

    @Test
    void thePinnedVersionsOwnMaximumGovernsInsteadOfTheDefault() {
        Fixture capped = fixture(AttemptStatus.SUBMITTED, GradingMode.MANUAL, 50);

        assertThatThrownBy(() -> gradingService.grade(
                capped.challengeId, capped.attemptId, new BigDecimal("51"), capped.professorId, false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("maximum of 50");
        assertNothingWritten(capped);

        gradingService.grade(capped.challengeId, capped.attemptId, new BigDecimal("50"), capped.professorId, false, TestOrganizations.TEST_ORGANIZATION);
        assertThat(capped.attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private record Fixture(UUID attemptId, UUID challengeId, UUID courseId, UUID professorId, AttemptEntity attempt) {
    }

    private Fixture fixture(AttemptStatus status, GradingMode mode, Integer maxScore) {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(courseId)
                .status(status).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(mode).maxScore(maxScore).build();
        AttemptResultEntity preliminary = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId).score(new BigDecimal("40")).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(preliminary));
        when(resultRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        return new Fixture(attemptId, challengeId, courseId, UUID.randomUUID(), attempt);
    }

    private void assertNothingWritten(Fixture f) {
        assertThat(f.attempt.getStatus()).isNotEqualTo(AttemptStatus.COMPLETED);
        verify(attemptRepository, never()).save(any());
        verify(resultRepository, never()).save(any());
        verify(resultRepository, never()).saveAndFlush(any());
        verifyNoInteractions(closureOutbox, progressService);
    }

    @Test
    void manualGradingAwardsConfiguredCoinsWhenPresent() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MANUAL).coins(150).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("75.00"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("150.00");
    }

    @Test
    void manualGradingUsesDifficultyForFlatVersions() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MANUAL)
                .xp(375).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("75.00"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(188);
    }

    @Test
    void manualGradingSuppressesQualityAndTimeVariationWhenDisabled() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .resolutionDurationSeconds(700L)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .timeLimitMinutes(20).mandatory(false).gradingMode(GradingMode.MANUAL)
                .xp(250).qualityVariationEnabled(false).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // Proportional XP ignores quality/time variations regardless of their flag.
        gradingService.grade(challengeId, attemptId, new BigDecimal("95.00"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(238);
    }

    @Test
    void manualGradingDoesNotApplyQualityOrTimeDeltas() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .resolutionDurationSeconds(700L)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .timeLimitMinutes(20).mandatory(false).gradingMode(GradingMode.MANUAL)
                .xp(250).qualityVariationEnabled(true).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        // 250 * 95% = 237.5 -> 238; quality/time variations do not apply.
        gradingService.grade(challengeId, attemptId, new BigDecimal("95.00"), professorId, false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(238);
    }

    @ParameterizedTest
    @EnumSource(value = GradingMode.class, names = {"MANUAL", "MIXED"})
    void approvedManualGradeWaitsForAnAnnouncedAiEvaluation(GradingMode mode) {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder().gradingMode(mode).build());
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getCompletedAt()).isNull();
        assertThat(attempt.getCoins()).isNull();
        assertThat(attempt.getExperience()).isNull();
        verify(closureOutbox).recordStatusChange(attempt, ChallengeType.PRACTICAL);
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verifyNoInteractions(progressService);
        assertThatThrownBy(() -> gradingService.grade(
                attempt.getChallengeId(), attempt.getId(), new BigDecimal("90"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    @Test
    void approvedManualGradeWaitsWhenTutorEnabledEvenIfUnannounced() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).build());
        attempt.setTutorEnabled(true);
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.UNANNOUNCED, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"),
                UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getCompletedAt()).isNull();
        assertThat(attempt.getCoins()).isNull();
        assertThat(attempt.getExperience()).isNull();
        verify(closureOutbox).recordStatusChange(attempt, ChallengeType.PRACTICAL);
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verifyNoInteractions(progressService);
    }

    @Test
    void approvedManualGradeDoesNotWaitWhenTutorDisabledAndUnannounced() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).build());
        attempt.setTutorEnabled(false);
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.UNANNOUNCED, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"),
                UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getCompletedAt()).isNotNull();
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void approvedManualGradeDoesNotWaitWhenTutorWaitGateDisabledEvenIfTutorEnabled() {
        ManualGradingService disabledGradingService = new ManualGradingService(
                attemptRepository, resultRepository, versionRepository, challengeRepository,
                closureOutbox, progressService, new AttemptOutcomeCalculator(new AttemptRewardRules()),
                snapshotReader, courseAccess,
                aiFinalizer, mock(AttemptExperienceBreakdownStore.class), streakService,
                new AttemptAiWaitProperties(false),
                new AttemptRewardEligibility(attemptRepository, mock(StreakScopeLock.class)));
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).build());
        attempt.setTutorEnabled(true);
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.UNANNOUNCED, null));

        disabledGradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"),
                UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getCompletedAt()).isNotNull();
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void approvedManualGradeWaitsWhenAnnouncedPendingEvenIfTutorWaitGateDisabled() {
        ManualGradingService disabledGradingService = new ManualGradingService(
                attemptRepository, resultRepository, versionRepository, challengeRepository,
                closureOutbox, progressService, new AttemptOutcomeCalculator(new AttemptRewardRules()),
                snapshotReader, courseAccess,
                aiFinalizer, mock(AttemptExperienceBreakdownStore.class), streakService,
                new AttemptAiWaitProperties(false),
                new AttemptRewardEligibility(attemptRepository, mock(StreakScopeLock.class)));
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).build());
        attempt.setTutorEnabled(true);
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        disabledGradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"),
                UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getCompletedAt()).isNull();
        verify(closureOutbox).recordStatusChange(attempt, ChallengeType.PRACTICAL);
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verifyNoInteractions(progressService);
    }

    @Test
    void rejectsManualScoresAboveThePinnedWideScale() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).maxScore(1000).build());
        assertThatThrownBy(() -> gradingService.grade(attempt.getChallengeId(), attempt.getId(),
                new BigDecimal("1001"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ValidationException.class);
        verify(resultRepository, never()).saveAndFlush(any());
    }

    @Test
    void maxProportionalManualGradeWaitsForAnnouncedAi() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(100)
                .build());
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("75"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getExperience()).isNull();
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void maxProportionalManualGradeConvertsAScoreOnAnotherScaleToAPercentage() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(1000)
                .approvalThreshold(600)
                .build());
        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);

        gradingService.grade(attempt.getChallengeId(), attempt.getId(),
                new BigDecimal("750"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(150);
        verify(resultRepository).saveAndFlush(result.capture());
        assertThat(result.getValue().getScore()).isEqualByComparingTo("750");
    }

    @Test
    void maxProportionalManualGradeRewardsTheLatePenalizedScoreKeptOnTheChallengeScale() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 20, 12, 0);
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(1000)
                .approvalThreshold(600)
                .dueDate(dueDate)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY)
                .latePenaltyPercent(25)
                .build());
        attempt.setSubmittedAt(dueDate.plusHours(2));
        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);

        gradingService.grade(attempt.getChallengeId(), attempt.getId(),
                new BigDecimal("1000"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        verify(resultRepository).saveAndFlush(result.capture());
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(result.getValue().getScore()).isEqualByComparingTo("750");
        assertThat(result.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempt.getExperience()).isEqualTo(150);
    }

    @Test
    void terminalNeutralAiDoesNotDelayTheManualClosure() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).build());
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.TERMINAL_NEUTRAL, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void failedManualGradeDoesNotWaitForAi() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).build());
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("40"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isZero();
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
    }

    @Test
    void perfectManualGradeCanEarnTheMaximumOnAnotherScoreScale() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL).maxScore(10).approvalThreshold(6).xp(250).build());

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), BigDecimal.TEN, UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getExperience()).isEqualTo(250);
    }

    @Test
    void configuredLlmComplexityOverridesCorrectionComplexityForManualRewards() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MIXED).llmComplexity("high").build());
        attempt.setCategory(ChallengeCategory.LLM);
        attempt.setCorrectionComplexity("low");
        when(snapshotReader.decode(any())).thenReturn(SNAPSHOT);

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getExperience()).isEqualTo(24);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
    }

    private AttemptEntity prepareAwaitingGrade(ChallengeVersionEntity version) {
        version.setId(UUID.randomUUID());
        version.setChallengeId(UUID.randomUUID());
        version.setDifficulty(ChallengeDifficulty.MEDIUM);
        if (version.getApprovalThreshold() == null) {
            version.setApprovalThreshold(60);
        }
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).challengeId(version.getChallengeId()).challengeVersionId(version.getId())
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID()).category(ChallengeCategory.NORMAL)
                .status(version.getGradingMode() == GradingMode.MIXED
                        ? AttemptStatus.PENDING_MANUAL : AttemptStatus.SUBMITTED).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attempt.getId(), TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(version.getId())).thenReturn(Optional.of(version));
        when(challengeRepository.findById(version.getChallengeId())).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(version.getChallengeId()).type(ChallengeType.PRACTICAL).build()));
        when(resultRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(resultRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        if (version.getGradingMode() == GradingMode.MIXED) {
            when(resultRepository.findFirstByAttemptId(attempt.getId())).thenReturn(Optional.of(
                    AttemptResultEntity.builder().attemptId(attempt.getId()).score(new BigDecimal("50")).build()));
        }
        return attempt;
    }

    @Test
    void aMissingAttemptAnswersNotFoundBeforeGradingAnything() {
        UUID attemptId = UUID.randomUUID();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> gradingService.grade(
                        UUID.randomUUID(), attemptId, new BigDecimal("70.00"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);

        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
        verifyNoInteractions(progressService);
    }

    @Test
    void aMissingPinnedVersionRefusesToGrade() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .status(AttemptStatus.SUBMITTED).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> gradingService.grade(
                        challengeId, attemptId, new BigDecimal("70.00"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeVersionUnavailableException.class);

        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void aMissingChallengeFailsAfterGradingButBeforeTheClosureEvent() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MANUAL).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.empty());
        when(resultRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        assertThatThrownBy(() -> gradingService.grade(
                        challengeId, attemptId, new BigDecimal("75.00"), UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeNotFoundException.class);

        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void latePenaltyAppliesWhenAttemptIsFlaggedLateUnderPenaltyPolicy() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isLate(true).rewardParametersSnapshot("snapshot").build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId).gradingMode(GradingMode.MANUAL)
                .difficulty(ChallengeDifficulty.MEDIUM).approvalThreshold(50)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY).latePenaltyPercent(25).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(resultRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("80.00"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), result.capture());
        assertThat(result.getValue().getScore()).isEqualByComparingTo("60.00");
        assertThat(result.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
    }

    @Test
    void latePenaltyAppliesWhenAttemptSubmittedPastPersonalTimerWithNullDueDate() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime expiresAt = LocalDateTime.of(2026, 10, 15, 12, 0);
        LocalDateTime submittedAt = expiresAt.plusMinutes(10);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .expiresAt(expiresAt).submittedAt(submittedAt)
                .rewardParametersSnapshot("snapshot").build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId).gradingMode(GradingMode.MANUAL)
                .dueDate(null).difficulty(ChallengeDifficulty.MEDIUM).approvalThreshold(60)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY).latePenaltyPercent(10).build();

        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attemptId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(resultRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        gradingService.grade(challengeId, attemptId, new BigDecimal("100.00"), UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), result.capture());
        assertThat(result.getValue().getScore()).isEqualByComparingTo("90.00");
        assertThat(result.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
    }

    private AttemptEntity manualAttemptReadyToGrade() {
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .isMandatory(false).rewardParametersSnapshot("snapshot").build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false).gradingMode(GradingMode.MANUAL).build();
        when(attemptRepository.findByIdAndOrganizationIdForUpdate(attempt.getId(), TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(resultRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        return attempt;
    }

    @Test
    void manualGradePaysTheStreakBonusBeforeTheClosureEvent() {
        AttemptEntity attempt = manualAttemptReadyToGrade();

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("75.00"),
                UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);

        InOrder order = inOrder(streakService, closureOutbox);
        order.verify(streakService).evaluateAndClaim(eq(attempt), any());
        order.verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void manualGradeKeepsTheStreakBonusInTheStoredTotals() {
        AttemptEntity attempt = manualAttemptReadyToGrade();





        when(streakService.evaluateAndClaim(any(), any())).thenReturn(
                new StreakRewards(new StreakCounters(3, 3, 3, 0, 0),
                        List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 20, 5))));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("75.00"),
                UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);

        assertThat(attempt.getCoins()).isEqualByComparingTo("55.00");
        assertThat(attempt.getExperience()).isEqualTo(208);
    }

    @Test
    void manualGradeLeavingSubmittedRecordsStatusChange() {
        AttemptEntity attempt = prepareAwaitingGrade(ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MIXED).build());
        when(aiFinalizer.resolveAiInput(attempt.getId(), null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        gradingService.grade(attempt.getChallengeId(), attempt.getId(), new BigDecimal("80"),
                UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION);

        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closureOutbox).recordStatusChange(captor.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
    }
}

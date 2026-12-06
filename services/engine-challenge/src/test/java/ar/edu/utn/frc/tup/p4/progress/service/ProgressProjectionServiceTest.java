package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.progress.persistence.ProgressScopeLock;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService.AttemptHistory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

/**
 * Pruebas unitarias de aislamiento para {@link ProgressProjectionService}.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProgressProjectionService Unit Tests")
class ProgressProjectionServiceTest {

    @Mock
    private ChallengeRepository challengeRepository;

    @Mock
    private AttemptRepository attemptRepository;

    @Mock
    private AttemptResultRepository attemptResultRepository;

    @Mock
    private ChallengeProgressRepository challengeProgressRepository;

    @Mock
    private ProgressScopeLock scopeLock;

    @InjectMocks
    private ProgressProjectionService service;

    private UUID studentId;
    private UUID challengeId;
    private UUID courseId;
    private UUID updatedBy;
    private ChallengeEntity challenge;
    private ChallengeVersionEntity version;

    @BeforeEach
    void setUp() {
        studentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        updatedBy = UUID.randomUUID();

        challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .currentVersion(1)
                .build();

        version = ChallengeVersionEntity.builder()
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(2)
                .build();
    }

    @Test
    void pageRefreshReusesExistingRowsWithoutChangingAnUnchangedProjection() {
        UUID secondId = UUID.randomUUID();
        ChallengeEntity second = ChallengeEntity.builder().id(secondId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).build();
        LocalDateTime previousUpdate = LocalDateTime.of(2026, 10, 1, 12, 0);
        ChallengeProgressEntity unchanged = ChallengeProgressEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).status(ChallengeProgressStatus.NOT_STARTED)
                .attemptsUsed(0).attemptsLeft(3).updatedAt(previousUpdate).build();
        ChallengeProgressEntity changed = ChallengeProgressEntity.builder().id(UUID.randomUUID())
                .challengeId(secondId).status(ChallengeProgressStatus.FAILED)
                .attemptsUsed(3).attemptsLeft(0).build();
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdIn(
                TestOrganizations.TEST_ORGANIZATION, studentId, courseId, List.of(challengeId, secondId)))
                .thenReturn(List.of(unchanged, changed));
        when(challengeProgressRepository.save(changed)).thenReturn(changed);

        var stored = service.storedProjections(TestOrganizations.TEST_ORGANIZATION, studentId,
                List.of(challengeId, secondId), courseId);
        AttemptHistory empty = new AttemptHistory(List.of(), List.of());
        assertThat(service.refresh(studentId, challenge, courseId, updatedBy, empty, 2,
                Optional.ofNullable(stored.get(challengeId)))).isSameAs(unchanged);
        assertThat(unchanged.getUpdatedAt()).isEqualTo(previousUpdate);
        assertThat(service.refresh(studentId, second, courseId, updatedBy, empty, 2,
                Optional.ofNullable(stored.get(secondId)))).isSameAs(changed);
        assertThat(changed.getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(changed.getAttemptsUsed()).isZero();
        assertThat(changed.getAttemptsLeft()).isEqualTo(3);
        verify(challengeProgressRepository, never()).findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(
                any(), any(), any(), any());
        verify(challengeProgressRepository, never()).save(unchanged);
    }

    @Test
    void aPageLoadsBothHistoriesAndTheirResultsAsOneBatch() {
        UUID secondChallenge = UUID.randomUUID();
        AttemptEntity first = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).category(ChallengeCategory.NORMAL).build();
        AttemptEntity second = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(secondChallenge)
                .attemptNumber(1).status(AttemptStatus.COMPLETED).category(ChallengeCategory.NORMAL).build();
        AttemptResultEntity result = AttemptResultEntity.builder().attemptId(first.getId())
                .score(BigDecimal.TEN).status(AcademicResultStatus.PASSED).build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                TestOrganizations.TEST_ORGANIZATION, studentId, courseId, List.of(challengeId, secondChallenge)))
                .thenReturn(List.of(first, second));
        when(attemptResultRepository.findByAttemptIdIn(any())).thenReturn(List.of(result));
        var histories = service.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId,
                List.of(challengeId, secondChallenge), courseId);
        assertThat(histories.get(challengeId).gradeResults()).containsExactly(result);
        assertThat(histories.get(secondChallenge).attempts()).containsExactly(second);
        assertThat(histories.get(secondChallenge).gradeResults()).isEmpty();
        verify(attemptResultRepository).findByAttemptIdIn(any());
    }

    @Test
    void aPageHistoryKeepsTheResultOfAnLlmAttemptSoItCompletesTheChallenge() {
        AttemptEntity llm = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .status(AttemptStatus.COMPLETED).category(ChallengeCategory.LLM).build();
        AttemptEntity recovery = AttemptEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .status(AttemptStatus.COMPLETED).category(ChallengeCategory.RECOVERY).build();
        AttemptResultEntity passed = AttemptResultEntity.builder().attemptId(llm.getId())
                .score(BigDecimal.TEN).status(AcademicResultStatus.PASSED).build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndCourseIdAndChallengeIdInAndDeletedAtIsNull(
                TestOrganizations.TEST_ORGANIZATION, studentId, courseId, List.of(challengeId)))
                .thenReturn(List.of(llm, recovery));
        when(attemptResultRepository.findByAttemptIdIn(List.of(llm.getId()))).thenReturn(List.of(passed));

        AttemptHistory history = service.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId,
                List.of(challengeId), courseId).get(challengeId);

        assertThat(history.gradeAttempts()).containsExactly(llm);
        assertThat(history.gradeResults()).containsExactly(passed);
        assertThat(ProgressRules.status(0, 1, history.attempts(), history.gradeResults()))
                .isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("refresh: crea nueva proyeccion cuando no existe previamente")
    void refreshCreatesNewProjectionWhenNotFound() {
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                new AttemptHistory(List.of(), List.of()), version.getRetries());

        assertThat(result).isNotNull();
        assertThat(result.getStudentId()).isEqualTo(studentId);
        assertThat(result.getChallengeId()).isEqualTo(challengeId);
        assertThat(result.getCourseId()).isEqualTo(courseId);
        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(result.getAttemptsUsed()).isEqualTo(0);
        assertThat(result.getAttemptsLeft()).isEqualTo(3);
        assertThat(result.getCreatedBy()).isEqualTo(updatedBy);
    }

    @Test
    @DisplayName("refresh: usa studentId como createdBy si updatedBy es nulo al crear nueva proyeccion")
    void refreshUsesStudentIdAsCreatedByWhenUpdatedByIsNull() {
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, null,
                new AttemptHistory(List.of(), List.of()), null);

        assertThat(result.getCreatedBy()).isEqualTo(studentId);
        assertThat(result.getAttemptsLeft()).isEqualTo(1);
    }

    @Test
    @DisplayName("refresh: actualiza proyeccion existente en progreso cuando hay intento pendiente")
    void refreshUpdatesExistingProjectionInProgressWhenPendingAttemptExists() {
        ChallengeProgressEntity existing = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(studentId)
                .challengeId(challengeId)
                .courseId(courseId)
                .status(ChallengeProgressStatus.NOT_STARTED)
                .attemptsUsed(0)
                .attemptsLeft(3)
                .createdBy(studentId)
                .createdAt(LocalDateTime.now().minusHours(1))
                .build();

        AttemptEntity pendingAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .effectiveRetries(2)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.of(existing));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(pendingAttempt));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy);

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(result.getAttemptsUsed()).isEqualTo(1);
        assertThat(result.getAttemptsLeft()).isEqualTo(2);
        assertThat(result.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("refresh: calcula estado COMPLETED cuando el resultado es PASSED")
    void refreshCalculatesCompletedStatusWhenResultIsPassed() {
        ChallengeProgressEntity existing = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(studentId)
                .challengeId(challengeId)
                .courseId(courseId)
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(1)
                .attemptsLeft(2)
                .build();

        UUID attemptId = UUID.randomUUID();
        AttemptEntity completedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .attemptNumber(1)
                .effectiveRetries(2)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .build();

        AttemptResultEntity resultEntity = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.of(existing));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(completedAttempt));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(resultEntity));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy);

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    @DisplayName("refresh: no acredita un resultado preliminar de un intento anulado")
    void refreshIgnoresPreliminaryResultOfAnAnnulledAttempt() {
        ChallengeProgressEntity existing = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(studentId)
                .challengeId(challengeId)
                .courseId(courseId)
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(1)
                .attemptsLeft(0)
                .build();

        UUID attemptId = UUID.randomUUID();
        AttemptEntity annulled = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .attemptNumber(1)
                .effectiveRetries(0)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.FAILED)
                .closureReason("CANCELLED")
                .build();
        AttemptResultEntity preliminary = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .build();
        ChallengeVersionEntity noRetries = ChallengeVersionEntity.builder()
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(0)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.of(existing));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(annulled));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(preliminary));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy);

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.FAILED);
        assertThat(result.getAttemptsUsed()).isEqualTo(1);
        assertThat(result.getAttemptsLeft()).isZero();
    }

    @Test
    @DisplayName("refresh: un intento legacy sin marca de presupuesto sigue consumiendo el reintento")
    void refreshCountsLegacyAttemptWithoutBudgetMarker() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity legacy = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity passed = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(legacy));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(passed));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                service.history(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId), version.getRetries());

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(result.getAttemptsUsed()).isEqualTo(1);
        assertThat(result.getAttemptsLeft()).isEqualTo(2);
    }

    @Test
    @DisplayName("refresh: un intento asincrono pendiente no consume presupuesto y queda IN_PROGRESS")
    void refreshKeepsPendingAsyncAttemptInProgressWithZeroUsed() {
        AttemptEntity pendingAsync = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(Boolean.FALSE)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(pendingAsync));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                service.history(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId), version.getRetries());

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(result.getAttemptsUsed()).isZero();
        assertThat(result.getAttemptsLeft()).isEqualTo(3);
    }

    @Test
    @DisplayName("refresh: un intento fallido marcado como no computable no consume presupuesto")
    void refreshIgnoresAFailedAttemptExcludedFromTheBudget() {
        AttemptEntity failedAsync = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.FAILED)
                .closureReason("PROVISIONING_FAILED")
                .countsTowardBudget(Boolean.FALSE)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(failedAsync));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                service.history(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId), version.getRetries());

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(result.getAttemptsUsed()).isZero();
        assertThat(result.getAttemptsLeft()).isEqualTo(3);
    }

    @Test
    @DisplayName("refresh: un intento marcado como computable consume el presupuesto")
    void refreshCountsAnAttemptExplicitlyMarkedForTheBudget() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity activated = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(Boolean.TRUE)
                .build();
        AttemptResultEntity failed = AttemptResultEntity.builder()
                .attemptId(attemptId)
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity noRetries = ChallengeVersionEntity.builder()
                .challengeId(challengeId)
                .versionNumber(1)
                .retries(0)
                .build();

        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(activated));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(failed));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                service.history(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId), noRetries.getRetries());

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.FAILED);
        assertThat(result.getAttemptsUsed()).isEqualTo(1);
        assertThat(result.getAttemptsLeft()).isZero();
    }

    @Test
    @DisplayName("history: un intento no computable no pide ni publica su resultado")
    void historyLeavesOutResultsOfAttemptsExcludedFromTheBudget() {
        UUID budgetId = UUID.randomUUID();
        UUID excludedId = UUID.randomUUID();
        AttemptEntity budget = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(budgetId)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(Boolean.TRUE)
                .build();
        AttemptEntity excluded = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(excludedId)
                .attemptNumber(2)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .countsTowardBudget(Boolean.FALSE)
                .build();
        AttemptResultEntity budgetResult = AttemptResultEntity.builder()
                .attemptId(budgetId)
                .status(AcademicResultStatus.PASSED)
                .build();

        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(budget, excluded));
        when(attemptResultRepository.findByAttemptIdIn(List.of(budgetId))).thenReturn(List.of(budgetResult));

        AttemptHistory history = service.history(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId);

        assertThat(history.attempts()).containsExactly(budget, excluded);
        assertThat(history.normalAttempts()).containsExactly(budget);
        assertThat(history.gradeResults()).containsExactly(budgetResult);
    }

    @Test
    @DisplayName("refresh: deja intacta una proyeccion cuyos valores no cambian")
    void refreshLeavesAnUnchangedProjectionUntouched() {
        LocalDateTime lastChange = LocalDateTime.now().minusDays(1);
        ChallengeProgressEntity existing = projection(ChallengeProgressStatus.NOT_STARTED, 0, 3, lastChange);
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.of(existing));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                new AttemptHistory(List.of(), List.of()), version.getRetries());

        assertThat(result).isSameAs(existing);
        assertThat(result.getUpdatedAt()).isEqualTo(lastChange);
        verify(challengeProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("refresh: guarda la proyeccion cuando solo cambian los intentos restantes")
    void refreshStoresAProjectionWhoseRetryBudgetChanged() {
        LocalDateTime lastChange = LocalDateTime.now().minusDays(1);
        ChallengeProgressEntity existing = projection(ChallengeProgressStatus.NOT_STARTED, 0, 3, lastChange);
        ChallengeVersionEntity moreRetries = ChallengeVersionEntity.builder()
                .challengeId(challengeId)
                .versionNumber(2)
                .retries(3)
                .build();
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.of(existing));
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                new AttemptHistory(List.of(), List.of()), moreRetries.getRetries());

        assertThat(result.getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(result.getAttemptsLeft()).isEqualTo(4);
        assertThat(result.getUpdatedAt()).isAfter(lastChange);
    }

    @Test
    @DisplayName("history: separa los intentos normales y pide solo sus resultados")
    void historyKeepsOnlyTheResultsOfNormalAttempts() {
        AttemptEntity normal = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptEntity recovery = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(2)
                .category(ChallengeCategory.RECOVERY)
                .status(AttemptStatus.COMPLETED)
                .build();
        AttemptResultEntity normalResult = AttemptResultEntity.builder()
                .attemptId(normal.getId())
                .status(AcademicResultStatus.FAILED)
                .build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(normal, recovery));
        when(attemptResultRepository.findByAttemptIdIn(List.of(normal.getId()))).thenReturn(List.of(normalResult));

        AttemptHistory history = service.history(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId);

        assertThat(history.attempts()).containsExactly(normal, recovery);
        assertThat(history.normalAttempts()).containsExactly(normal);
        assertThat(history.gradeResults()).containsExactly(normalResult);
    }

    @Test
    @DisplayName("preview: revoking the only passing result removes completion without writing")
    void previewRevokesTheOnlyPassingResult() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity completed = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).attemptNumber(1)
                .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        AttemptResultEntity passed = AttemptResultEntity.builder().attemptId(attemptId)
                .score(BigDecimal.valueOf(80)).status(AcademicResultStatus.PASSED).build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(completed));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(passed));

        ProgressProjectionService.ProgressPreview preview = service.previewResultChange(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId,
                courseId, attemptId, BigDecimal.valueOf(40), AcademicResultStatus.FAILED);

        assertThat(preview.previousStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(preview.proposedStatus()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        assertThat(preview.attemptsUsed()).isEqualTo(1);
        assertThat(preview.attemptsLeft()).isEqualTo(2);
        verify(challengeProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("preview: a result missing from course history fails explicitly")
    void previewRejectsMissingResult() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity completed = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).attemptNumber(1)
                .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(completed));

        assertThatThrownBy(() -> service.previewResultChange(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, attemptId,
                BigDecimal.valueOf(40), AcademicResultStatus.FAILED))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing from course progress history");
        verify(challengeProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("preview: revising a recovery attempt leaves normal progress unchanged")
    void previewRecoveryDoesNotChangeNormalProgress() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity recovery = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).attemptNumber(1)
                .category(ChallengeCategory.RECOVERY).status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(recovery));

        ProgressProjectionService.ProgressPreview preview = service.previewResultChange(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId,
                courseId, attemptId, BigDecimal.valueOf(40), AcademicResultStatus.FAILED);

        assertThat(preview.previousStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(preview.proposedStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(preview.attemptsUsed()).isZero();
        verify(challengeProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("preview: another passing result preserves completion")
    void previewKeepsCompletionWhenAnotherAttemptPassed() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        AttemptEntity first = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(firstId).attemptNumber(1)
                .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        AttemptEntity second = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(secondId).attemptNumber(2)
                .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        AttemptResultEntity firstPassed = AttemptResultEntity.builder().attemptId(firstId)
                .status(AcademicResultStatus.PASSED).build();
        AttemptResultEntity secondPassed = AttemptResultEntity.builder().attemptId(secondId)
                .status(AcademicResultStatus.PASSED).build();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(first, second));
        when(attemptResultRepository.findByAttemptIdIn(List.of(firstId, secondId)))
                .thenReturn(List.of(firstPassed, secondPassed));

        ProgressProjectionService.ProgressPreview preview = service.previewResultChange(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId,
                courseId, firstId, BigDecimal.valueOf(40), AcademicResultStatus.FAILED);

        assertThat(preview.previousStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(preview.proposedStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(preview.attemptsUsed()).isEqualTo(2);
        assertThat(preview.attemptsLeft()).isEqualTo(1);
        verify(challengeProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("preview: an attempt outside the course history fails explicitly")
    void previewRejectsAttemptOutsideCourse() {
        UUID attemptId = UUID.randomUUID();
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of());

        assertThatThrownBy(() -> service.previewResultChange(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId, attemptId,
                BigDecimal.valueOf(40), AcademicResultStatus.FAILED))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Attempt is missing from course progress history");
    }

    @Test
    @DisplayName("updateOnAttemptClosed: no realiza refresh si el desafio no existe")
    void updateOnAttemptClosedDoesNothingWhenChallengeNotFound() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.empty());

        service.updateOnAttemptClosed(studentId, challengeId, courseId, updatedBy);

        verify(challengeProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("updateOnAttemptClosed: refresca exitosamente usando la version actual del desafio")
    void updateOnAttemptClosedRefreshesSuccessfullyWithVersion() {
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(frozenAttempt(2)));
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.updateOnAttemptClosed(studentId, challengeId, courseId, updatedBy);

        ArgumentCaptor<ChallengeProgressEntity> captor = ArgumentCaptor.forClass(ChallengeProgressEntity.class);
        verify(challengeProgressRepository).save(captor.capture());
        assertThat(captor.getValue().getStudentId()).isEqualTo(studentId);
        assertThat(captor.getValue().getChallengeId()).isEqualTo(challengeId);
    }

    @Test
    @DisplayName("updateOnAttemptClosed: maneja desafio sin version actual")
    void updateOnAttemptClosedHandlesChallengeWithoutCurrentVersion() {
        ChallengeEntity noVersionChallenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .currentVersion(null)
                .build();

        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(noVersionChallenge));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(frozenAttempt(2)));
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.updateOnAttemptClosed(studentId, challengeId, courseId, updatedBy);

        verify(challengeProgressRepository).save(any(ChallengeProgressEntity.class));
    }

    private AttemptEntity frozenAttempt(int effectiveRetries) {
        return AttemptEntity.builder()
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .effectiveRetries(effectiveRetries)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .createdAt(LocalDateTime.now())
                .build();
    }

    @Test
    @DisplayName("refresh: una lectura publica usa el cupo prospectivo aunque exista un intento LLM")
    void prospectiveAllowanceWinsOverAProvisionalLlmRow() {
        AttemptEntity provisionalLlm = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .category(ChallengeCategory.LLM)
                .status(AttemptStatus.COMPLETED)
                .effectiveRetries(9)
                .createdAt(LocalDateTime.now())
                .build();
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // The caller resolves min(version.retries = 2, cohort ceiling = 4); the provisional
        // LLM row value 9 never reaches the projection.
        assertThat(ProgressRules.seriesRetries(List.of(provisionalLlm), version.getRetries(), 4))
                .isEqualTo(2);
        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy,
                new AttemptHistory(List.of(provisionalLlm), List.of()), 2);
        assertThat(result.getAttemptsUsed()).isZero();
        assertThat(result.getAttemptsLeft()).isEqualTo(3);
    }

    @Test
    @DisplayName("refresh: el cierre de una serie sin NORMAL reutiliza el cupo persistido del intento LLM")
    void closureOfALlmOnlySeriesReusesThePersistedAllowance() {
        AttemptEntity provisionalLlm = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .category(ChallengeCategory.LLM)
                .status(AttemptStatus.COMPLETED)
                .effectiveRetries(5)
                .createdAt(LocalDateTime.now())
                .build();
        when(challengeProgressRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(Optional.empty());
        when(challengeProgressRepository.save(any(ChallengeProgressEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of(provisionalLlm));

        ChallengeProgressEntity result = service.refresh(studentId, challenge, courseId, updatedBy);

        assertThat(result.getAttemptsLeft()).isEqualTo(6);
    }

    @Test
    void failedProvisioningDoesNotFreezeThePublicRetryAllowance() {
        AttemptEntity failed = AttemptEntity.builder()
                .id(UUID.randomUUID()).attemptNumber(1).category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.FAILED).countsTowardBudget(false).effectiveRetries(1).build();
        AttemptEntity started = AttemptEntity.builder()
                .id(UUID.randomUUID()).attemptNumber(1).category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED).countsTowardBudget(true).effectiveRetries(3).build();

        assertThat(ProgressRules.hasStartedSeries(List.of(failed))).isFalse();
        assertThat(ProgressRules.seriesRetries(List.of(failed), 4, 2)).isEqualTo(2);
        assertThat(ProgressRules.seriesRetries(List.of(failed, started), 4, 2)).isEqualTo(3);
    }

    @Test
    @DisplayName("refresh: el cierre de una serie sin intentos no inventa un cupo")
    void closureOfASeriesWithoutAttemptsFails() {
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId)).thenReturn(List.of());

        assertThrows(IllegalStateException.class, () -> service.refresh(
                studentId, challenge, courseId, updatedBy));
    }

    @Test
    @DisplayName("refresh: un NORMAL sin cupo congelado no se reemplaza por el cupo de la version")
    void normalAttemptWithoutFrozenAllowanceFailsOnBothPaths() {
        AttemptEntity legacy = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .createdAt(LocalDateTime.now())
                .build();
        AttemptHistory legacyHistory = new AttemptHistory(List.of(legacy), List.of());

        assertThrows(IllegalStateException.class,
                () -> ProgressRules.seriesRetries(legacyHistory.attempts(), version.getRetries(), 2));
        assertThrows(IllegalStateException.class,
                () -> ProgressRules.closureSeriesRetries(legacyHistory.attempts()));
    }

    private ChallengeProgressEntity projection(
            ChallengeProgressStatus status, int attemptsUsed, int attemptsLeft, LocalDateTime updatedAt) {
        return ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(studentId)
                .challengeId(challengeId)
                .courseId(courseId)
                .status(status)
                .attemptsUsed(attemptsUsed)
                .attemptsLeft(attemptsLeft)
                .createdBy(studentId)
                .createdAt(updatedAt)
                .updatedAt(updatedAt)
                .build();
    }
}

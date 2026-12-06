package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptAiEvaluationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptAiEvaluationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/** Reception tests for deferred Tema 07 AI evaluations forwarded by Tema 05 (issue #245). */
class AttemptAiEvaluationServiceTest {

    private AttemptRepository attempts;
    private ChallengeRepository challenges;
    private AttemptAiEvaluationRepository aiEvaluations;
    private AttemptRewardFinalizer finalizer;
    private AttemptAiEvaluationService service;

    private UUID attemptId;
    private UUID studentId;
    private UUID courseId;
    private UUID challengeId;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        challenges = mock(ChallengeRepository.class);
        aiEvaluations = mock(AttemptAiEvaluationRepository.class);
        finalizer = mock(AttemptRewardFinalizer.class);

        attemptId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(attemptId.toString())
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(aiEvaluations.findById(any())).thenReturn(Optional.empty());
        when(aiEvaluations.findByAttemptId(attemptId)).thenReturn(List.of());

        service = new AttemptAiEvaluationService(attempts, challenges, aiEvaluations, finalizer);
    }

    @Test
    void storesDeferredFactWhileCorrectionIsMissing() {
        AiEvaluationRequest request = deferredRequest();

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, request);

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.STORED);
        ArgumentCaptor<AttemptAiEvaluationEntity> saved = ArgumentCaptor.forClass(AttemptAiEvaluationEntity.class);
        verify(aiEvaluations).save(saved.capture());
        assertThat(saved.getValue().getSourceEventType())
                .isEqualTo(AiEvaluationStates.SCORE_DEFERRED);
        verify(finalizer).finalizePendingAttempt(attemptId);
    }

    @Test
    void finalizesWaitingCorrectionOnTerminalScore() {
        when(finalizer.finalizePendingAttempt(attemptId)).thenReturn(true);

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, calculatedRequest(76));

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.FINALIZED);
        verify(aiEvaluations).save(any(AttemptAiEvaluationEntity.class));
    }

    @Test
    void terminalFactOnTutorWaitingAttemptFinalizesInsteadOfLateRegistering() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(true)
                .tutorEnabled(true)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(attemptId.toString())
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(finalizer.finalizePendingAttempt(attemptId)).thenReturn(true);

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, calculatedRequest(85));

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.FINALIZED);
        assertThat(outcome).isNotEqualTo(AttemptAiEvaluationService.Outcome.LATE_REGISTERED);
        verify(aiEvaluations).save(any(AttemptAiEvaluationEntity.class));
        verify(finalizer).finalizePendingAttempt(attemptId);
    }

    @Test
    void duplicateSameContentAnswersDuplicateWithoutEffects() {
        AiEvaluationRequest request = calculatedRequest(76);
        when(aiEvaluations.findById(request.sourceEventId())).thenReturn(Optional.of(storedRow(request)));

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, request);

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.DUPLICATE);
        verify(aiEvaluations, never()).save(any());
        verify(finalizer, never()).finalizePendingAttempt(any());
    }

    @Test
    void reusedIdentityWithDifferentContentConflicts() {
        AiEvaluationRequest request = calculatedRequest(76);
        AttemptAiEvaluationEntity stored = storedRow(request);
        stored.setScore(90);
        when(aiEvaluations.findById(request.sourceEventId())).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class);
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void contextMismatchNeverAutocreates() {
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_DEFERRED,
                courseId, UUID.randomUUID(), null, null, OffsetDateTime.now(), null, null, null);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class);
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void theoreticalChallengeIsRejected() {
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);

        assertThatThrownBy(() -> service.receive(attemptId, deferredRequest()))
                .isInstanceOf(AttemptResultConflictException.class);
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void deferredAfterTerminalIsSupersededForAudit() {
        when(aiEvaluations.findByAttemptId(attemptId))
                .thenReturn(List.of(storedRow(calculatedRequest(76))));

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, deferredRequest());

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.SUPERSEDED);
        ArgumentCaptor<AttemptAiEvaluationEntity> saved = ArgumentCaptor.forClass(AttemptAiEvaluationEntity.class);
        verify(aiEvaluations).save(saved.capture());
        assertThat(saved.getValue().getSourceEventType())
                .isEqualTo(AiEvaluationStates.SCORE_DEFERRED);
        verify(finalizer, never()).finalizePendingAttempt(any());
    }

    @Test
    void conflictingTerminalRequiresReconciliation() {
        when(aiEvaluations.findByAttemptId(attemptId))
                .thenReturn(List.of(storedRow(calculatedRequest(80))));

        assertThatThrownBy(() -> service.receive(attemptId, calculatedRequest(90)))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    @Test
    void lateFactOnClosedAttemptOnlyRegisters() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(UUID.randomUUID())
                .studentId(studentId).courseId(courseId)
                .status(AttemptStatus.COMPLETED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(attemptId.toString()).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, calculatedRequest(76));

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.LATE_REGISTERED);
        verify(aiEvaluations).save(any(AttemptAiEvaluationEntity.class));
        verify(finalizer, never()).finalizePendingAttempt(any());
    }

    @Test
    void scoreWithoutCalculatedTypeIsRejected() {
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_DEFERRED,
                courseId, studentId, 70, null, OffsetDateTime.now(), null, null, null);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(ValidationException.class);
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void unknownTypeIsRejected() {
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(), "SCORE_UNKNOWN",
                courseId, studentId, null, null, OffsetDateTime.now(), null, null, null);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(ValidationException.class);
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void anAttemptThatIsGoneAnswersNotFoundInsteadOfCreatingAFact() {
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.receive(attemptId, deferredRequest()))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void aRepeatedTerminalWithTheSameEffectiveContentIsKeptForAudit() {
        AiEvaluationRequest request = calculatedRequest(76);
        AttemptAiEvaluationEntity effective = storedRow(request);
        effective.setSourceEventId(UUID.randomUUID());
        when(aiEvaluations.findByAttemptId(attemptId)).thenReturn(List.of(effective));

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, request);

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.EFFECTIVE_DUPLICATE);
        verify(aiEvaluations).save(any(AttemptAiEvaluationEntity.class));
        verify(finalizer, never()).finalizePendingAttempt(any());
    }

    @Test
    void aLateFactOnAClosedAttemptStillClearsTheStalePendingFlag() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(UUID.randomUUID())
                .studentId(studentId).courseId(courseId)
                .status(AttemptStatus.COMPLETED).category(ChallengeCategory.NORMAL)
                .aiEvaluationPending(true)
                .correctionIdempotencyKey(attemptId.toString()).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        AttemptAiEvaluationService.Outcome outcome = service.receive(attemptId, calculatedRequest(76));

        assertThat(outcome).isEqualTo(AttemptAiEvaluationService.Outcome.LATE_REGISTERED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        verify(attempts).save(attempt);
    }

    @Test
    void aCalculatedTypeWithoutAScoreIsRejected() {
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_CALCULATED,
                courseId, studentId, null, UUID.randomUUID(), OffsetDateTime.now(), null, null, null);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("needs score_uso_ia");
        verify(aiEvaluations, never()).save(any());
    }

    @Test
    void aNonCalculatedTypeCarryingARubricIsRejected() {
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_DEFERRED,
                courseId, studentId, null, UUID.randomUUID(), OffsetDateTime.now(), null, null, null);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("rubric_version_id");
        verify(aiEvaluations, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void anAiScoreOutsideTheTutorScaleIsRejected(int score) {
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_CALCULATED,
                courseId, studentId, score, UUID.randomUUID(), OffsetDateTime.now(), null, null, null);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("0 and 100");
        verify(aiEvaluations, never()).save(any());
    }

    private AiEvaluationRequest deferredRequest() {
        return new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_DEFERRED,
                courseId, studentId, null, null, OffsetDateTime.now(), null, null, null);
    }

    private AiEvaluationRequest calculatedRequest(int score) {
        return new AiEvaluationRequest(
                UUID.randomUUID(), AiEvaluationStates.SCORE_CALCULATED,
                courseId, studentId, score, UUID.randomUUID(), OffsetDateTime.now(), null, null, null);
    }

    private AttemptAiEvaluationEntity storedRow(AiEvaluationRequest request) {
        return AttemptAiEvaluationEntity.builder()
                .sourceEventId(request.sourceEventId())
                .attemptId(attemptId)
                .sourceEventType(request.sourceEventType())
                .score(request.aiUsageScore())
                .rubricVersionId(request.rubricVersionId())
                .courseCohortId(request.courseCohortId())
                .learnerId(request.learnerId())
                .build();
    }
}

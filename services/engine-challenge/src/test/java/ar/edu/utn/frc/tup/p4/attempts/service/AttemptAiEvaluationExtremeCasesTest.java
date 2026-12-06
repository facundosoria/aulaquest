package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/**
 * Extreme validation, boundary scores, and race condition tests
 * for {@link AttemptAiEvaluationService}.
 */
class AttemptAiEvaluationExtremeCasesTest {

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

        AttemptEntity defaultAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(studentId)
                .courseId(courseId)
                .status(AttemptStatus.STARTED)
                .build();

        when(attempts.findByIdForUpdate(attemptId))
                .thenReturn(Optional.of(defaultAttempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL))
                .thenReturn(true);

        service = new AttemptAiEvaluationService(
                attempts, challenges, aiEvaluations, finalizer);
    }

    @ParameterizedTest
    @ValueSource(ints = {-100, -1, 101, 1000, Integer.MAX_VALUE})
    @DisplayName("rejects calculated score outside 0-100 range")
    void rejectsScoresOutOfRange(int outOfRangeScore) {
        AiEvaluationRequest request = calculatedRequest(
                UUID.randomUUID(), outOfRangeScore, UUID.randomUUID());

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("AI usage score must be within 0 and 100");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 50, 100})
    @DisplayName("accepts valid boundary scores 0, 50, and 100")
    void acceptsValidBoundaryScores(int boundaryScore) {
        AiEvaluationRequest request = calculatedRequest(
                UUID.randomUUID(), boundaryScore, UUID.randomUUID());
        when(finalizer.finalizePendingAttempt(attemptId)).thenReturn(true);

        AttemptAiEvaluationService.Outcome outcome =
                service.receive(attemptId, request);

        assertThat(outcome)
                .isEqualTo(AttemptAiEvaluationService.Outcome.FINALIZED);
        verify(aiEvaluations).save(any(AttemptAiEvaluationEntity.class));
    }

    @Test
    @DisplayName("throws AttemptNotFoundException when attempt does not exist")
    void throwsWhenAttemptNotFound() {
        UUID unknownId = UUID.randomUUID();
        when(attempts.findByIdForUpdate(unknownId)).thenReturn(Optional.empty());
        AiEvaluationRequest request = calculatedRequest(
                UUID.randomUUID(), 85, UUID.randomUUID());

        assertThatThrownBy(() -> service.receive(unknownId, request))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("rejects AI evaluation for non-practical challenge")
    void rejectsNonPracticalChallenge() {
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL))
                .thenReturn(false);
        AiEvaluationRequest request = calculatedRequest(
                UUID.randomUUID(), 85, UUID.randomUUID());

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("does not belong to a practical");
    }

    @Test
    @DisplayName("rejects AI evaluation with mismatched course cohort")
    void rejectsMismatchedCourseCohort() {
        UUID mismatchedCourse = UUID.randomUUID();
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(),
                "SCORE_CALCULATED",
                mismatchedCourse,
                studentId,
                85,
                UUID.randomUUID(),
                OffsetDateTime.now(),
                null,
                null,
                1);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("context does not match attempt");
    }

    @Test
    @DisplayName("rejects AI evaluation with mismatched learner")
    void rejectsMismatchedLearner() {
        UUID mismatchedLearner = UUID.randomUUID();
        AiEvaluationRequest request = new AiEvaluationRequest(
                UUID.randomUUID(),
                "SCORE_CALCULATED",
                courseId,
                mismatchedLearner,
                85,
                UUID.randomUUID(),
                OffsetDateTime.now(),
                null,
                null,
                1);

        assertThatThrownBy(() -> service.receive(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("context does not match attempt");
    }

    @Test
    @DisplayName("rejects duplicate source event ID with altered score")
    void rejectsDuplicateEventIdWithAlteredScore() {
        UUID eventId = UUID.randomUUID();
        UUID rubricId = UUID.randomUUID();
        AttemptAiEvaluationEntity stored = AttemptAiEvaluationEntity.builder()
                .sourceEventId(eventId)
                .attemptId(attemptId)
                .sourceEventType("SCORE_CALCULATED")
                .score(80)
                .rubricVersionId(rubricId)
                .courseCohortId(courseId)
                .learnerId(studentId)
                .build();
        when(aiEvaluations.findById(eventId)).thenReturn(Optional.of(stored));

        AiEvaluationRequest tamperedRequest = calculatedRequest(
                eventId, 90, rubricId);

        assertThatThrownBy(() -> service.receive(attemptId, tamperedRequest))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("identity reused with different content");
    }

    @Test
    @DisplayName("rejects conflicting terminal score when terminal event exists")
    void rejectsConflictingTerminalScore() {
        AttemptAiEvaluationEntity existingTerminal =
                AttemptAiEvaluationEntity.builder()
                        .sourceEventId(UUID.randomUUID())
                        .attemptId(attemptId)
                        .sourceEventType("SCORE_CALCULATED")
                        .score(75)
                        .rubricVersionId(UUID.randomUUID())
                        .build();
        when(aiEvaluations.findByAttemptId(attemptId))
                .thenReturn(List.of(existingTerminal));

        AiEvaluationRequest differentTerminal = calculatedRequest(
                UUID.randomUUID(), 85, UUID.randomUUID());

        assertThatThrownBy(() -> service.receive(attemptId, differentTerminal))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("already has a terminal AI evaluation");
    }

    @Test
    @DisplayName("supersedes non-terminal event when terminal already exists")
    void supersedesNonTerminalWhenTerminalExists() {
        AttemptAiEvaluationEntity existingTerminal =
                AttemptAiEvaluationEntity.builder()
                        .sourceEventId(UUID.randomUUID())
                        .attemptId(attemptId)
                        .sourceEventType("SCORE_CALCULATED")
                        .score(90)
                        .rubricVersionId(UUID.randomUUID())
                        .build();
        when(aiEvaluations.findByAttemptId(attemptId))
                .thenReturn(List.of(existingTerminal));

        AiEvaluationRequest nonTerminal = new AiEvaluationRequest(
                UUID.randomUUID(),
                "SCORE_DEFERRED",
                courseId,
                studentId,
                null,
                null,
                OffsetDateTime.now(),
                null,
                null,
                1);

        AttemptAiEvaluationService.Outcome outcome =
                service.receive(attemptId, nonTerminal);

        assertThat(outcome)
                .isEqualTo(AttemptAiEvaluationService.Outcome.SUPERSEDED);
        verify(aiEvaluations).save(any(AttemptAiEvaluationEntity.class));
    }

    @Test
    @DisplayName("clears aiEvaluationPending flag when registering late on completed attempt")
    void clearsPendingFlagOnCompletedAttempt() {
        AttemptEntity completedAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(studentId)
                .courseId(courseId)
                .status(AttemptStatus.COMPLETED)
                .aiEvaluationPending(true)
                .build();
        when(attempts.findByIdForUpdate(attemptId))
                .thenReturn(Optional.of(completedAttempt));

        AiEvaluationRequest request = calculatedRequest(
                UUID.randomUUID(), 95, UUID.randomUUID());

        AttemptAiEvaluationService.Outcome outcome =
                service.receive(attemptId, request);

        assertThat(outcome)
                .isEqualTo(AttemptAiEvaluationService.Outcome.LATE_REGISTERED);
        assertThat(completedAttempt.getAiEvaluationPending()).isFalse();
        verify(attempts).save(completedAttempt);
    }

    @Test
    @DisplayName("preserves null aiEvaluationPending without saving on failed attempt")
    void preservesNullPendingFlagOnFailedAttempt() {
        AttemptEntity failedAttempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .studentId(studentId)
                .courseId(courseId)
                .status(AttemptStatus.FAILED)
                .aiEvaluationPending(null)
                .build();
        when(attempts.findByIdForUpdate(attemptId))
                .thenReturn(Optional.of(failedAttempt));

        AiEvaluationRequest request = calculatedRequest(
                UUID.randomUUID(), 60, UUID.randomUUID());

        AttemptAiEvaluationService.Outcome outcome =
                service.receive(attemptId, request);

        assertThat(outcome)
                .isEqualTo(AttemptAiEvaluationService.Outcome.LATE_REGISTERED);
        verify(attempts, never()).save(any(AttemptEntity.class));
    }

    @Test
    @DisplayName("handles nullable optional fields in entity builder safely")
    void handlesNullableFieldsSafely() {
        UUID eventId = UUID.randomUUID();
        AiEvaluationRequest minimalRequest = new AiEvaluationRequest(
                eventId,
                "SCORE_DEFERRED",
                courseId,
                studentId,
                null,
                null,
                null,
                null,
                null,
                null);

        AttemptAiEvaluationService.Outcome outcome =
                service.receive(attemptId, minimalRequest);

        assertThat(outcome)
                .isEqualTo(AttemptAiEvaluationService.Outcome.STORED);

        ArgumentCaptor<AttemptAiEvaluationEntity> captor =
                ArgumentCaptor.forClass(AttemptAiEvaluationEntity.class);
        verify(aiEvaluations).save(captor.capture());

        AttemptAiEvaluationEntity saved = captor.getValue();
        assertThat(saved.getSourceEventId()).isEqualTo(eventId);
        assertThat(saved.getOccurredAt()).isNull();
        assertThat(saved.getReason()).isNull();
        assertThat(saved.getRetryFrom()).isNull();
        assertThat(saved.getAttemptCount()).isNull();
    }

    private AiEvaluationRequest calculatedRequest(
            UUID eventId, Integer score, UUID rubricVersion) {
        return new AiEvaluationRequest(
                eventId,
                "SCORE_CALCULATED",
                courseId,
                studentId,
                score,
                rubricVersion,
                OffsetDateTime.now(),
                null,
                null,
                1);
    }
}

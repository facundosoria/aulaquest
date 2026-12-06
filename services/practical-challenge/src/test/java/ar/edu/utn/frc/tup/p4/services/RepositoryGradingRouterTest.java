package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RepositoryGradingRouterTest {

    private static final String ATTEMPT = "attempt-1";

    private AttemptJpaRepository attempts;
    private LlmGradingVersionService versions;
    private LlmGradingInferenceStore store;
    private TeacherCorrectionJpaRepository teacherCorrections;
    private LlmGradingRecoveryService recovery;
    private GradingInputLoader loader;
    private RepositoryGradingRouter router;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        versions = mock(LlmGradingVersionService.class);
        store = mock(LlmGradingInferenceStore.class);
        teacherCorrections = mock(TeacherCorrectionJpaRepository.class);
        recovery = mock(LlmGradingRecoveryService.class);
        loader = mock(GradingInputLoader.class);
        ObjectProvider<GradingInputLoader> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(loader);
        router = new RepositoryGradingRouter(attempts, versions, store, teacherCorrections, recovery, provider);
    }

    @Test
    void anInternalAttemptNeverReachesInference() {
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.INTERNAL)));

        var route = router.route(ATTEMPT, UUID.randomUUID());

        assertThat(route.action()).isEqualTo(RepositoryGradingDispatchPolicy.Action.INTERNAL_EVALUATION);
        verify(loader, never()).load(any(), any());
    }

    @Test
    void aTeacherCorrectionWinsAndStopsScheduledWork() {
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM)));
        when(teacherCorrections.existsByAttemptId(ATTEMPT)).thenReturn(true);

        var route = router.route(ATTEMPT, UUID.randomUUID());

        assertThat(route.action()).isEqualTo(RepositoryGradingDispatchPolicy.Action.TEACHER_CORRECTED);
        verify(recovery).cancelForTeacher(ATTEMPT);
        verify(store, never()).reserve(any());
    }

    @Test
    void missingProvenanceWaitsInsteadOfBecomingAGrade() {
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM)));
        when(loader.load(any(), any())).thenThrow(new IllegalStateException("no frozen requirements"));

        var route = router.route(ATTEMPT, UUID.randomUUID());

        assertThat(route.action()).isEqualTo(RepositoryGradingDispatchPolicy.Action.WAIT_FOR_RECOVERY);
        assertThat(route.snapshot()).isNull();
        verify(store, never()).reserve(any());
    }

    @Test
    void anEligibleLlmAttemptReservesItsInputAndSchedulesDispatch() {
        var request = mock(GradingInferenceRequest.class);
        when(request.inferenceId()).thenReturn(UUID.randomUUID());
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM)));
        when(loader.load(any(), any())).thenReturn(request);
        when(store.reserve(request)).thenReturn(mock(LlmGradingInferenceStore.Snapshot.class));

        var route = router.route(ATTEMPT, UUID.randomUUID());

        assertThat(route.action()).isEqualTo(RepositoryGradingDispatchPolicy.Action.PREPARE_INFERENCE);
        assertThat(route.snapshot()).isNotNull();
        verify(store).reserve(request);
        verify(recovery, never()).schedule(any(), any(), any());
    }

    private static AttemptEntity attempt(GradingEvaluator evaluator) {
        return AttemptEntity.builder().id(ATTEMPT)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                .creationDatetime(Instant.now()).gradingEvaluator(evaluator).build();
    }
}

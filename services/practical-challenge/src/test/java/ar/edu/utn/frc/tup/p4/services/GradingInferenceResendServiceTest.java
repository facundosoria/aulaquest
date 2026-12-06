package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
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

class GradingInferenceResendServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-04T10:30:00Z");
    private static final String COHORT = "cohort-1";

    private final UUID id = UUID.randomUUID();
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private final LlmGradingInferenceStore store = mock(LlmGradingInferenceStore.class);
    private final LlmInferenceTransport peer = mock(LlmInferenceTransport.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<LlmInferenceTransport> transport = mock(ObjectProvider.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final GradingInferenceRetryService retries = mock(GradingInferenceRetryService.class);
    private final LlmGradingInferenceEntity row = mock(LlmGradingInferenceEntity.class);
    private GradingInferenceResendService service;

    @BeforeEach
    void setUp() {
        service = new GradingInferenceResendService(inferences, store, transport, attempts, retries);
        when(transport.getIfAvailable()).thenReturn(peer);
        var attempt = mock(AttemptEntity.class);
        when(attempt.getCourseCohortId()).thenReturn(COHORT);
        when(attempts.findById("attempt")).thenReturn(Optional.of(attempt));
        when(inferences.findById(id)).thenReturn(Optional.of(row));
        when(row.getPlanOperationId()).thenReturn(id);
        when(row.getState()).thenReturn(GradingInferenceState.UNKNOWN);
        when(row.getAttemptId()).thenReturn("attempt");
        when(row.getAttemptNo()).thenReturn(2);
        when(retries.scheduleRetry(id)).thenReturn(true);
    }

    @Test
    void anUnknownAttemptOlderThanTheResendWindowIsCancelledAndSentAgainUnderANewIdentity() {
        assertThat(service.resend(id, NOW)).isTrue();

        InOrder order = Mockito.inOrder(peer, store, retries);
        order.verify(peer).cancel(COHORT, GradingWireRequest.wireInferenceId(id, 2));
        order.verify(store).abandonUncertain(id, NOW);
        order.verify(retries).scheduleRetry(id);
    }

    @Test
    void aFailedCancelDoesNotBlockTheResend() {
        when(peer.cancel(any(), any())).thenThrow(new IllegalStateException("peer down"));

        assertThat(service.resend(id, NOW)).isTrue();

        verify(store).abandonUncertain(id, NOW);
        verify(retries).scheduleRetry(id);
    }

    @Test
    void aSpentRetryBudgetReportsThatNothingWasSentAgain() {
        when(retries.scheduleRetry(id)).thenReturn(false);

        assertThat(service.resend(id, NOW)).isFalse();

        verify(store).abandonUncertain(id, NOW);
    }

    @Test
    void anOutcomeRecordedMeanwhileWinsOverTheResend() {
        when(store.abandonUncertain(id, NOW)).thenThrow(new IllegalStateException("not uncertain"));

        assertThat(service.resend(id, NOW)).isFalse();

        verify(retries, never()).scheduleRetry(any());
    }

    @Test
    void onlyAnUncertainPlanOperationIsResent() {
        when(row.getState()).thenReturn(GradingInferenceState.COMPLETED);
        assertThat(service.resend(id, NOW)).isFalse();

        when(row.getState()).thenReturn(GradingInferenceState.UNKNOWN);
        when(row.getPlanOperationId()).thenReturn(null);
        assertThat(service.resend(id, NOW)).isFalse();

        when(inferences.findById(id)).thenReturn(Optional.empty());
        assertThat(service.resend(id, NOW)).isFalse();

        verify(peer, never()).cancel(any(), any());
        verify(store, never()).abandonUncertain(any(), any());
    }
}

package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Optional;
import java.util.UUID;
import java.util.List;

import static org.mockito.Mockito.*;

class LlmGradingCancellationServiceTest {
    @Test
    @SuppressWarnings("unchecked")
    void cancellationUsesTheCohortRatherThanTheAttemptAndLocalAuthorityWinsFirst() {
        var repository = mock(LlmGradingInferenceJpaRepository.class);
        var attempts = mock(AttemptJpaRepository.class);
        var store = mock(LlmGradingInferenceStore.class);
        var peer = mock(LlmInferenceTransport.class);
        ObjectProvider<LlmInferenceTransport> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(peer);
        var row = mock(LlmGradingInferenceEntity.class);
        UUID id = UUID.randomUUID();
        when(row.getId()).thenReturn(id);
        when(row.getState()).thenReturn(GradingInferenceState.UNKNOWN);
        when(repository.findAllByAttemptIdOrderById("attempt")).thenReturn(List.of(row));
        when(attempts.findById("attempt")).thenReturn(Optional.of(AttemptEntity.builder().courseCohortId("cohort").build()));
        var cancellation = new LlmGradingCancellationService(repository, store, provider, attempts);

        cancellation.cancelForAttempt("attempt");

        var order = inOrder(store, peer);
        order.verify(store).cancel(id);
        order.verify(peer).cancel("cohort", id);
        verify(peer, never()).cancel("attempt", id);
    }

    @Test
    @SuppressWarnings("unchecked")
    void allItemOperationsAreCancelledLocallyBeforeRemoteFailuresAndCompletedResultsArePreserved() {
        var repository = mock(LlmGradingInferenceJpaRepository.class);
        var attempts = mock(AttemptJpaRepository.class);
        var store = mock(LlmGradingInferenceStore.class);
        var peer = mock(LlmInferenceTransport.class);
        ObjectProvider<LlmInferenceTransport> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(peer);
        var first = mock(LlmGradingInferenceEntity.class);
        var second = mock(LlmGradingInferenceEntity.class);
        var completed = mock(LlmGradingInferenceEntity.class);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(first.getId()).thenReturn(a);
        when(second.getId()).thenReturn(b);
        when(first.getState()).thenReturn(GradingInferenceState.UNKNOWN);
        when(second.getState()).thenReturn(GradingInferenceState.PREPARED);
        when(completed.getState()).thenReturn(GradingInferenceState.COMPLETED);
        when(repository.findAllByAttemptIdOrderById("attempt")).thenReturn(List.of(first, second, completed));
        when(attempts.findById("attempt")).thenReturn(Optional.of(AttemptEntity.builder().courseCohortId("cohort").build()));
        when(peer.cancel("cohort", a)).thenThrow(new IllegalStateException("Peer unavailable"));
        new LlmGradingCancellationService(repository, store, provider, attempts).cancelForAttempt("attempt");
        var order = inOrder(store, peer);
        order.verify(store).cancel(a);
        order.verify(store).cancel(b);
        order.verify(peer).cancel("cohort", a);
        order.verify(peer).cancel("cohort", b);
        verify(store, times(2)).cancel(any());
    }
}

package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;

/** Unit tests for {@link PracticalProvisioningSweep}. */
class PracticalProvisioningSweepTest {

    private AttemptRepository attempts;
    private PracticalProvisioningContinuation continuation;
    private PracticalProvisioningSweep sweep;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptRepository.class);
        continuation = mock(PracticalProvisioningContinuation.class);
        AsyncProvisioningProperties settings =
                new AsyncProvisioningProperties(true, 1000L, 1000L, Duration.ofMinutes(10), 2);
        sweep = new PracticalProvisioningSweep(attempts, continuation, settings);
    }

    @Test
    void reconcilesPagesWithKeysetCursorAndRetriesPendingAbortsEvenOnFailure() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        UUID thirdId = UUID.randomUUID();
        AttemptEntity first = AttemptEntity.builder().id(firstId).build();
        AttemptEntity second = AttemptEntity.builder().id(secondId).build();
        AttemptEntity third = AttemptEntity.builder().id(thirdId).build();

        when(attempts.findAsyncProvisioningCandidates(null, PageRequest.of(0, 2)))
                .thenReturn(new SliceImpl<>(List.of(first, second), PageRequest.of(0, 2), true))
                .thenReturn(new SliceImpl<>(List.of(), PageRequest.of(0, 2), false));
        when(attempts.findAsyncProvisioningCandidates(secondId, PageRequest.of(0, 2)))
                .thenReturn(new SliceImpl<>(List.of(third), PageRequest.of(0, 2), false));
        doThrow(new IllegalStateException("boom")).when(continuation).reconcile(firstId);

        UUID abortFailId = UUID.randomUUID();
        UUID abortOkId = UUID.randomUUID();
        when(attempts.findPendingPracticalAborts(null, PageRequest.of(0, 2)))
                .thenReturn(List.of(abortFailId, abortOkId))
                .thenReturn(List.of());
        when(attempts.findPendingPracticalAborts(abortOkId, PageRequest.of(0, 2)))
                .thenReturn(List.of());
        doThrow(new IllegalStateException("abort boom")).when(continuation).retryAbort(abortFailId);

        sweep.reconcile();
        sweep.reconcile();
        sweep.reconcile();

        verify(continuation).reconcile(firstId);
        verify(continuation).reconcile(secondId);
        verify(continuation).reconcile(thirdId);
        verify(continuation).retryAbort(abortFailId);
        verify(continuation).retryAbort(abortOkId);
        verify(attempts, times(2)).findAsyncProvisioningCandidates(null, PageRequest.of(0, 2));
        verify(attempts).findAsyncProvisioningCandidates(secondId, PageRequest.of(0, 2));
        verify(attempts).findPendingPracticalAborts(abortOkId, PageRequest.of(0, 2));
    }
}

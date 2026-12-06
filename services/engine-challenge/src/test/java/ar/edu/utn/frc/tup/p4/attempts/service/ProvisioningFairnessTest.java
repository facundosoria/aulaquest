package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import java.time.Clock;
import java.time.Duration;
import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import org.springframework.data.domain.SliceImpl;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;

/** A failing organization's first batch must not monopolize scheduled maintenance. */
class ProvisioningFairnessTest {
    @Test
    void aFailedAbortDoesNotStarveTheFollowingAbort() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        PracticalProvisioningContinuation continuation = mock(PracticalProvisioningContinuation.class);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(attempts.findAsyncProvisioningCandidates(any(), any())).thenReturn(new SliceImpl<>(List.of()));
        when(attempts.findPendingPracticalAborts(eq(null), any())).thenReturn(List.of(first));
        when(attempts.findPendingPracticalAborts(eq(first), any())).thenReturn(List.of(second));
        doThrow(new IllegalStateException("Abort is temporarily unavailable")).when(continuation).retryAbort(first);
        PracticalProvisioningSweep sweep = new PracticalProvisioningSweep(attempts, continuation,
                new AsyncProvisioningProperties(false, 2500, 2500, Duration.ofMinutes(2), 1));
        sweep.reconcile();
        sweep.reconcile();
        verify(continuation).retryAbort(second);
    }

    @Test
    void staleSweepRotatesOrganizationsEvenWhenTheFirstBatchCannotClose() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID firstAttempt = UUID.randomUUID();
        UUID secondAttempt = UUID.randomUUID();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of(first, second));
        when(attempts.findStaleSyncProvisioningAttemptsForOrganization(eq(first),
                eq(AttemptStatus.PROVISIONING), any(), any(), any())).thenReturn(List.of(firstAttempt));
        when(attempts.findStaleSyncProvisioningAttemptsForOrganization(eq(second),
                eq(AttemptStatus.PROVISIONING), any(), any(), any())).thenReturn(List.of(secondAttempt));
        AttemptExpirationCandidates candidates = new AttemptExpirationCandidates(attempts, Clock.systemUTC(),
                new AttemptExpirationProperties(24, 72, 168, 48), 1);
        assertThat(candidates.staleProvisioning().candidates()).extracting(AttemptExpirationCandidates.Candidate::value)
                .containsExactly(firstAttempt);
        assertThat(candidates.staleProvisioning().candidates()).extracting(AttemptExpirationCandidates.Candidate::value)
                .containsExactly(secondAttempt);
    }
}

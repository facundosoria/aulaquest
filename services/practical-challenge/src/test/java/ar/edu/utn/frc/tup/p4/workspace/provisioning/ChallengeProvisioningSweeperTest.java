package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChallengeProvisioningSweeperTest {

    private static final Instant NOW = Instant.parse("2026-10-17T12:00:00Z");

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final ChallengeProvisioningDispatcher dispatcher = mock(ChallengeProvisioningDispatcher.class);
    private final ChallengeProvisioningProperties properties = new ChallengeProvisioningProperties();

    private final ChallengeProvisioningSweeper sweeper = new ChallengeProvisioningSweeper(repository, dispatcher,
            properties, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));

    @Test
    void handsEveryDueRowToTheExecutor() {
        properties.setSweeperBatchSize(2);
        when(repository.findDueForProvisioning(ProvisioningStatus.PROVISIONING, NOW, 5, PageRequest.of(0, 2)))
                .thenReturn(List.of("challenge-1", "challenge-2"));
        when(dispatcher.submit(any())).thenReturn(true);

        assertThat(sweeper.sweep()).isEqualTo(2);
        verify(dispatcher).submit("challenge-1");
        verify(dispatcher).submit("challenge-2");
    }

    @Test
    void stopsHandingOverWhenTheExecutorIsSaturated() {
        when(repository.findDueForProvisioning(any(), any(), anyInt(), any()))
                .thenReturn(List.of("challenge-1", "challenge-2"));
        when(dispatcher.submit("challenge-1")).thenReturn(false);

        assertThat(sweeper.sweep()).isEqualTo(0);
        verify(dispatcher, never()).submit("challenge-2");
    }

    @Test
    void anEmptySweepDoesNothing() {
        when(repository.findDueForProvisioning(any(), any(), anyInt(), any())).thenReturn(List.of());

        assertThat(sweeper.sweep()).isZero();
        verify(dispatcher, never()).submit(any());
    }

    @Test
    void aFailingSweepIsLoggedAndSwallowed() {
        when(repository.findDueForProvisioning(any(), any(), anyInt(), any()))
                .thenThrow(new IllegalStateException("database is gone"));

        assertThat(sweeper.sweep()).isZero();
        verify(dispatcher, never()).submit(any());
    }

    @Test
    void failsTheRowsThatUsedTheirWholeAttemptBudgetBeforeLookingForDueOnes() {
        when(repository.failExhausted(any(), any(), anyInt(), any(), any())).thenReturn(2);
        when(repository.findDueForProvisioning(any(), any(), anyInt(), any())).thenReturn(List.of());

        assertThat(sweeper.sweep()).isZero();

        verify(repository).failExhausted(ProvisioningStatus.PROVISIONING, ProvisioningStatus.FAILED, 5,
                "INTERNAL_ERROR", NOW);
    }

    @Test
    void theClaimBudgetFollowsTheConfiguredMaximumOfAttempts() {
        properties.setMaxAttempts(3);
        when(repository.findDueForProvisioning(any(), any(), anyInt(), any())).thenReturn(List.of());

        sweeper.sweep();

        verify(repository).findDueForProvisioning(eq(ProvisioningStatus.PROVISIONING), eq(NOW), eq(3), any());
    }
}

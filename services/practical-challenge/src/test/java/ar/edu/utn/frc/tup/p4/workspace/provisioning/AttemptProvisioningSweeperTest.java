package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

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

class AttemptProvisioningSweeperTest {

    private static final Instant NOW = Instant.parse("2026-10-18T12:00:00Z");

    private final AttemptJpaRepository repository = mock(AttemptJpaRepository.class);
    private final AttemptProvisioningDispatcher dispatcher = mock(AttemptProvisioningDispatcher.class);
    private final AttemptProvisioningProperties properties = new AttemptProvisioningProperties();

    private final AttemptProvisioningSweeper sweeper = new AttemptProvisioningSweeper(repository, dispatcher,
            properties, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));

    @Test
    void handsEveryDueRowToTheExecutor() {
        properties.setSweeperBatchSize(2);
        when(repository.findDueForProvisioning(ProvisioningStatus.PROVISIONING, NOW, 5, PageRequest.of(0, 2)))
                .thenReturn(List.of("attempt-1", "attempt-2"));
        when(dispatcher.submit(any())).thenReturn(true);

        assertThat(sweeper.sweep()).isEqualTo(2);
        verify(dispatcher).submit("attempt-1");
        verify(dispatcher).submit("attempt-2");
    }

    @Test
    void stopsHandingOverWhenTheExecutorIsSaturated() {
        when(repository.findDueForProvisioning(any(), any(), anyInt(), any()))
                .thenReturn(List.of("attempt-1", "attempt-2"));
        when(dispatcher.submit("attempt-1")).thenReturn(false);

        assertThat(sweeper.sweep()).isZero();
        verify(dispatcher, never()).submit("attempt-2");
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
    void theGuardRefusesANotReadyAttemptAndLetsAReadyOneThrough() {
        AttemptProvisioningGuard guard = new AttemptProvisioningGuard();
        AttemptEntity pending = AttemptEntity.builder().id("attempt-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
        AttemptEntity failed = AttemptEntity.builder().id("attempt-2")
                .provisioningStatus(ProvisioningStatus.FAILED).build();
        AttemptEntity ready = AttemptEntity.builder().id("attempt-3")
                .provisioningStatus(ProvisioningStatus.READY).build();
        AttemptEntity legacy = AttemptEntity.builder().id("attempt-4").build();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> guard.requireReady(pending))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException.class)
                .hasMessageContaining("still being prepared");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> guard.requireReady(failed))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException.class)
                .hasMessageContaining("could not be prepared");
        org.assertj.core.api.Assertions.assertThatCode(() -> guard.requireReady(ready)).doesNotThrowAnyException();
        org.assertj.core.api.Assertions.assertThatCode(() -> guard.requireReady(legacy)).doesNotThrowAnyException();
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

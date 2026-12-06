package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Barrido de recuperaciones pendientes")
class RecoveryProvisionSweepTest {

    private final RecoveryProvisionPending pending = mock(RecoveryProvisionPending.class);
    private final RecoveryProvisioningService provisioning = mock(RecoveryProvisioningService.class);
    private final RecoveryProvisionSweep sweep = new RecoveryProvisionSweep(pending, provisioning, 5);

    @Test
    @DisplayName("reintenta cada sección marcada en el contexto de su organización")
    void retriesEachMarkedSectionInItsOrganization() {
        UUID organization = UUID.randomUUID();
        UUID section = UUID.randomUUID();
        when(pending.oldest(5)).thenReturn(List.of(new RecoveryProvisionPending.Entry(section, organization)));
        UUID[] seen = new UUID[1];
        when(provisioning.retryPending(section)).thenAnswer(call -> {
            seen[0] = OrganizationContext.current().orElse(null);
            return true;
        });

        sweep.runScheduledSweep();

        assertThat(seen[0]).isEqualTo(organization);
    }

    @Test
    @DisplayName("una sección que falla no corta la pasada")
    void aFailureDoesNotStopThePass() {
        UUID broken = UUID.randomUUID();
        UUID healthy = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        when(pending.oldest(5)).thenReturn(List.of(
                new RecoveryProvisionPending.Entry(broken, organization),
                new RecoveryProvisionPending.Entry(healthy, organization)));
        when(provisioning.retryPending(broken)).thenThrow(new IllegalStateException("boom"));

        sweep.runScheduledSweep();

        verify(provisioning).retryPending(healthy);
    }

    @Test
    @DisplayName("un tamaño de pasada menor que uno se lee como uno")
    void aBatchSizeBelowOneReadsAsOne() {
        new RecoveryProvisionSweep(pending, provisioning, 0).runScheduledSweep();

        verify(pending).oldest(1);
    }
}

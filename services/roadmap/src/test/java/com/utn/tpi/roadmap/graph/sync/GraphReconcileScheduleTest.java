package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.GraphReport;
import com.utn.tpi.roadmap.dtos.GraphAdminDtos.RoadmapFailure;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Reconciliación periódica (T-18.2): con la copia encendida compara y marca;
 * apagada no toca ninguna base.
 */
@ExtendWith(MockitoExtension.class)
class GraphReconcileScheduleTest {

    @Mock
    private GraphReconciliation reconciliation;

    @Mock
    private GraphAvailability availability;

    /** Una pasada con un roadmap marcado otra vez y uno que falló. */
    private final GraphReport report = new GraphReport(3, 2, List.of(), List.of(),
            List.of(new RoadmapFailure(UUID.randomUUID(), "caído")), List.of(UUID.randomUUID()));

    private GraphReconcileSchedule schedule() {
        when(availability.isAvailable()).thenReturn(true);
        return new GraphReconcileSchedule(availability, reconciliation);
    }

    @Test
    void withTheCircuitOpenDoesNothing() {
        when(availability.isAvailable()).thenReturn(false);

        assertThat(new GraphReconcileSchedule(availability, reconciliation).reconcilePeriodically()).isEmpty();

        verifyNoInteractions(reconciliation);
    }

    @Test
    void reconcilesAndKeepsTheReport() {
        when(reconciliation.reconcile()).thenReturn(report);

        assertThat(schedule().reconcilePeriodically()).contains(report);
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void skipsTheTurnWhenAPassIsAlreadyRunning() {
        when(reconciliation.reconcile()).thenThrow(new ApiException(HttpStatus.CONFLICT, "graph.pass-running"));

        assertThat(schedule().reconcilePeriodically()).isEmpty();
    }

    @Test
    void aPassWithNothingToFixAlsoReturnsItsReport() {
        GraphReport clean = new GraphReport(1, 1, List.of(), List.of(), List.of(), List.of());
        when(reconciliation.reconcile()).thenReturn(clean);

        assertThat(schedule().reconcilePeriodically()).contains(clean);
    }
}

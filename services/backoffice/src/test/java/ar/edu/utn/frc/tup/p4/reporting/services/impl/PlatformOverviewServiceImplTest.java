package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OverviewStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.PlatformOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ReadModelFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.overview.PlatformOverviewCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Orchestration of the platform overview (B3): counts first, so a denied
 * caller never reads PAR-18 or the freshness; then the blocks and the time.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PlatformOverviewServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-23T22:00:00Z");

    @Mock
    private PlatformOverviewQuery platformOverviewQuery;

    @Mock
    private MinimumSampleProvider minimumSampleProvider;

    @Mock
    private ReadModelFreshnessProvider readModelFreshnessProvider;

    private PlatformOverviewServiceImpl service;

    @BeforeEach
    void setUp() {
        // A non-UTC zone, to check that the generation time travels in UTC.
        final Clock clock = Clock.fixed(NOW, ZoneId.of("America/Argentina/Cordoba"));
        service = new PlatformOverviewServiceImpl(
                platformOverviewQuery, minimumSampleProvider, readModelFreshnessProvider, clock);
    }

    @Test
    @DisplayName("Builds every block from the counts, with the freshness and the time in UTC")
    void getOverview_enoughStudents_buildsEveryBlock() {
        // GIVEN
        final PlatformOverviewCounts counts = new PlatformOverviewCounts(
                Map.of(RiskLevel.GREEN, 8L, RiskLevel.YELLOW, 1L, RiskLevel.RED, 1L),
                9, 6, 8, 30, 10, Map.of(AlertIndicator.FAILURE_RATE, 1L));
        final DataFreshnessDto freshness = DataFreshnessDto.builder().thresholdMinutes(60).sources(List.of()).build();
        when(platformOverviewQuery.findCounts()).thenReturn(counts);
        when(minimumSampleProvider.getMinimumSample()).thenReturn(5);
        when(readModelFreshnessProvider.freshness()).thenReturn(freshness);

        // WHEN
        final PlatformOverviewDto overview = service.getOverview();

        // THEN
        assertEquals(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC), overview.getGeneratedAt());
        assertEquals(ZoneOffset.UTC, overview.getGeneratedAt().getOffset());
        assertSame(freshness, overview.getFreshness());
        assertEquals(OverviewStatus.AVAILABLE, overview.getRiskDistribution().getStatus());
        assertEquals(10L, overview.getRiskDistribution().getEnrollments());
        assertEquals(9L, overview.getActiveStudents().getStudents());
        assertEquals(6L, overview.getActiveStudents().getLastSevenDays());
        assertEquals(0, overview.getApprovalRate().getPct().compareTo(new BigDecimal("75.0")));
        assertEquals(1L, overview.getOpenAlerts().getTotal());
        final InOrder order = inOrder(platformOverviewQuery, minimumSampleProvider, readModelFreshnessProvider);
        order.verify(platformOverviewQuery).findCounts();
        order.verify(minimumSampleProvider).getMinimumSample();
        order.verify(readModelFreshnessProvider).freshness();
    }

    @Test
    @DisplayName("A denied caller stops at the counts: PAR-18 and the freshness are never read")
    void getOverview_deniedCaller_neverReadsParametersOrFreshness() {
        // GIVEN
        when(platformOverviewQuery.findCounts()).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final AccessDeniedException thrown = assertThrows(AccessDeniedException.class, () -> service.getOverview());

        // THEN
        assertEquals("denied", thrown.getMessage());
        verifyNoInteractions(minimumSampleProvider, readModelFreshnessProvider);
    }
}

package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertIndicatorCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ChallengeOutcomeTotals;
import ar.edu.utn.frc.tup.p4.reporting.repositories.RiskLevelCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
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

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Reading of the overview counts (B3): the platform scope goes first, the
 * windows come from the clock and a sum over no rows counts as zero.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PlatformOverviewQueryImplTest {

    private static final Instant NOW = Instant.parse("2026-10-23T22:00:00Z");

    private static final OffsetDateTime SEVEN_DAYS_AGO = OffsetDateTime.parse("2026-10-16T22:00:00Z");

    private static final OffsetDateTime THIRTY_DAYS_AGO = OffsetDateTime.parse("2026-09-23T22:00:00Z");

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private StudentActivitySummaryRepository studentActivitySummaryRepository;

    @Mock
    private AlertRepository alertRepository;

    private PlatformOverviewQueryImpl query;

    @BeforeEach
    void setUp() {
        query = new PlatformOverviewQueryImpl(reportScopeResolver, studentActivitySummaryRepository,
                alertRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static RiskLevelCount riskRow(RiskLevel level, long enrollments) {
        return new RiskLevelCount() {
            @Override
            public RiskLevel getRiskLevel() {
                return level;
            }

            @Override
            public long getEnrollments() {
                return enrollments;
            }
        };
    }

    private static AlertIndicatorCount alertRow(AlertIndicator indicator, long alerts) {
        return new AlertIndicatorCount() {
            @Override
            public AlertIndicator getIndicator() {
                return indicator;
            }

            @Override
            public long getAlerts() {
                return alerts;
            }
        };
    }

    private static ChallengeOutcomeTotals totals(Long passed, Long failed) {
        return new ChallengeOutcomeTotals() {
            @Override
            public Long getPassed() {
                return passed;
            }

            @Override
            public Long getFailed() {
                return failed;
            }
        };
    }

    @Test
    @DisplayName("Resolves the platform scope first, then reads every aggregate with the clock windows")
    void findCounts_adminCaller_scopesFirstAndReadsEveryAggregate() {
        // GIVEN
        when(studentActivitySummaryRepository.countEnrollmentsByRiskLevel())
                .thenReturn(List.of(riskRow(RiskLevel.GREEN, 7), riskRow(RiskLevel.RED, 2)));
        when(studentActivitySummaryRepository.countDistinctStudents()).thenReturn(8L);
        when(studentActivitySummaryRepository.countDistinctStudentsActiveSince(SEVEN_DAYS_AGO)).thenReturn(5L);
        when(studentActivitySummaryRepository.countDistinctStudentsActiveSince(THIRTY_DAYS_AGO)).thenReturn(7L);
        when(studentActivitySummaryRepository.sumChallengeOutcomes()).thenReturn(totals(12L, 4L));
        when(alertRepository.countByIndicatorWithStatus(AlertStatus.ACTIVE))
                .thenReturn(List.of(alertRow(AlertIndicator.DROPOUT_RATE, 3)));

        // WHEN
        final PlatformOverviewCounts counts = query.findCounts();

        // THEN
        assertEquals(Map.of(RiskLevel.GREEN, 7L, RiskLevel.RED, 2L), counts.enrollmentsByRiskLevel());
        assertEquals(8L, counts.students());
        assertEquals(5L, counts.activeLast7Days());
        assertEquals(7L, counts.activeLast30Days());
        assertEquals(12L, counts.challengesPassed());
        assertEquals(4L, counts.challengesFailed());
        assertEquals(Map.of(AlertIndicator.DROPOUT_RATE, 3L), counts.openAlertsByIndicator());
        final InOrder order = inOrder(reportScopeResolver, studentActivitySummaryRepository);
        order.verify(reportScopeResolver).resolve(null);
        order.verify(studentActivitySummaryRepository).countEnrollmentsByRiskLevel();
    }

    @Test
    @DisplayName("Sums over no rows come back null from SQL and count as zero")
    void findCounts_noEnrollments_countsNullSumsAsZero() {
        // GIVEN
        when(studentActivitySummaryRepository.countEnrollmentsByRiskLevel()).thenReturn(List.of());
        when(studentActivitySummaryRepository.sumChallengeOutcomes()).thenReturn(totals(null, null));
        when(alertRepository.countByIndicatorWithStatus(AlertStatus.ACTIVE)).thenReturn(List.of());

        // WHEN
        final PlatformOverviewCounts counts = query.findCounts();

        // THEN
        assertEquals(0L, counts.students());
        assertEquals(0L, counts.challengesPassed());
        assertEquals(0L, counts.challengesFailed());
        assertEquals(Map.of(), counts.enrollmentsByRiskLevel());
        assertEquals(Map.of(), counts.openAlertsByIndicator());
    }

    @Test
    @DisplayName("A missing totals row counts as zero")
    void findCounts_nullTotalsRow_countsAsZero() {
        // GIVEN
        when(studentActivitySummaryRepository.countEnrollmentsByRiskLevel()).thenReturn(List.of());
        when(studentActivitySummaryRepository.sumChallengeOutcomes()).thenReturn(null);
        when(alertRepository.countByIndicatorWithStatus(AlertStatus.ACTIVE)).thenReturn(List.of());

        // WHEN
        final PlatformOverviewCounts counts = query.findCounts();

        // THEN
        assertEquals(0L, counts.challengesPassed());
        assertEquals(0L, counts.challengesFailed());
    }

    @Test
    @DisplayName("A caller denied the platform scope reads no row")
    void findCounts_deniedCaller_readsNoRow() {
        // GIVEN
        when(reportScopeResolver.resolve(null)).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        final AccessDeniedException thrown = assertThrows(AccessDeniedException.class, () -> query.findCounts());

        // THEN
        assertEquals("denied", thrown.getMessage());
        verifyNoInteractions(studentActivitySummaryRepository, alertRepository);
    }

    @Test
    @DisplayName("Both activity windows are measured from the same instant of the clock")
    void findCounts_activityWindows_comeFromTheClock() {
        // GIVEN
        when(studentActivitySummaryRepository.countEnrollmentsByRiskLevel()).thenReturn(List.of());
        when(studentActivitySummaryRepository.countDistinctStudentsActiveSince(any(OffsetDateTime.class)))
                .thenAnswer(call -> SEVEN_DAYS_AGO.equals(call.getArgument(0)) ? 1L : 2L);
        when(alertRepository.countByIndicatorWithStatus(AlertStatus.ACTIVE)).thenReturn(List.of());

        // WHEN
        final PlatformOverviewCounts counts = query.findCounts();

        // THEN
        assertEquals(1L, counts.activeLast7Days());
        assertEquals(2L, counts.activeLast30Days());
    }
}

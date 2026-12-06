package ar.edu.utn.frc.tup.p4.reporting.services.overview;

import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.ActiveStudentsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.ApprovalRateDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OpenAlertsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OverviewStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.RiskDistributionDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Blocks of the platform overview (B3): PAR-18 hides the aggregates about
 * students, no data is null and never zero, and the open alerts are always shown.
 */
@Tag("unit")
class PlatformOverviewCalculatorTest {

    private static final int MINIMUM_SAMPLE = 5;

    private static PlatformOverviewCounts counts(long students, long passed, long failed) {
        return new PlatformOverviewCounts(
                Map.of(RiskLevel.GREEN, 4L, RiskLevel.RED, 2L),
                students, 3, 4, passed, failed,
                Map.of(AlertIndicator.FAILURE_RATE, 2L, AlertIndicator.INACTIVITY_DAYS, 1L));
    }

    private static PlatformOverviewCounts empty() {
        return new PlatformOverviewCounts(Map.of(), 0, 0, 0, 0, 0, Map.of());
    }

    @Test
    @DisplayName("Without students every block about students is NO_DATA with null values")
    void studentBlocks_noStudents_areNoDataWithNullValues() {
        // GIVEN
        final PlatformOverviewCounts counts = empty();

        // WHEN
        final RiskDistributionDto risk = PlatformOverviewCalculator.riskDistribution(counts, MINIMUM_SAMPLE);
        final ActiveStudentsDto active = PlatformOverviewCalculator.activeStudents(counts, MINIMUM_SAMPLE);
        final ApprovalRateDto approval = PlatformOverviewCalculator.approvalRate(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.NO_DATA, risk.getStatus());
        assertNull(risk.getEnrollments());
        assertNull(risk.getLevels());
        assertEquals(OverviewStatus.NO_DATA, active.getStatus());
        assertNull(active.getStudents());
        assertNull(active.getLastSevenDays());
        assertNull(active.getLastThirtyDays());
        assertEquals(OverviewStatus.NO_DATA, approval.getStatus());
        assertNull(approval.getPct());
        assertNull(approval.getResolvedChallenges());
    }

    @Test
    @DisplayName("One student below PAR-18 hides every block about students")
    void studentBlocks_oneBelowMinimumSample_areInsufficientSample() {
        // GIVEN
        final PlatformOverviewCounts counts = counts(MINIMUM_SAMPLE - 1, 3, 1);

        // WHEN
        final RiskDistributionDto risk = PlatformOverviewCalculator.riskDistribution(counts, MINIMUM_SAMPLE);
        final ActiveStudentsDto active = PlatformOverviewCalculator.activeStudents(counts, MINIMUM_SAMPLE);
        final ApprovalRateDto approval = PlatformOverviewCalculator.approvalRate(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.INSUFFICIENT_SAMPLE, risk.getStatus());
        assertNull(risk.getLevels());
        assertEquals(OverviewStatus.INSUFFICIENT_SAMPLE, active.getStatus());
        assertNull(active.getStudents());
        assertEquals(OverviewStatus.INSUFFICIENT_SAMPLE, approval.getStatus());
        assertNull(approval.getPct());
    }

    @Test
    @DisplayName("Exactly PAR-18 students shows the risk with every level, absent ones as zero")
    void riskDistribution_exactlyMinimumSample_showsEveryLevel() {
        // GIVEN
        final PlatformOverviewCounts counts = counts(MINIMUM_SAMPLE, 3, 1);

        // WHEN
        final RiskDistributionDto risk = PlatformOverviewCalculator.riskDistribution(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.AVAILABLE, risk.getStatus());
        assertEquals(6L, risk.getEnrollments());
        assertEquals(Map.of(RiskLevel.GREEN, 4L, RiskLevel.YELLOW, 0L, RiskLevel.RED, 2L), risk.getLevels());
    }

    @Test
    @DisplayName("Exactly PAR-18 students shows the students and both activity windows")
    void activeStudents_exactlyMinimumSample_showsTheCounts() {
        // GIVEN
        final PlatformOverviewCounts counts = counts(MINIMUM_SAMPLE, 3, 1);

        // WHEN
        final ActiveStudentsDto active = PlatformOverviewCalculator.activeStudents(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.AVAILABLE, active.getStatus());
        assertEquals(5L, active.getStudents());
        assertEquals(3L, active.getLastSevenDays());
        assertEquals(4L, active.getLastThirtyDays());
    }

    @Test
    @DisplayName("The approval rate is passed over resolved, rounded half up to one decimal")
    void approvalRate_twoOfThree_roundsHalfUpToOneDecimal() {
        // GIVEN
        final PlatformOverviewCounts counts = counts(MINIMUM_SAMPLE, 2, 1);

        // WHEN
        final ApprovalRateDto approval = PlatformOverviewCalculator.approvalRate(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.AVAILABLE, approval.getStatus());
        assertEquals(0, new BigDecimal("66.7").compareTo(approval.getPct()));
        assertEquals(3L, approval.getResolvedChallenges());
    }

    @Test
    @DisplayName("A rate that ends in five rounds up")
    void approvalRate_exactHalf_roundsUp() {
        // GIVEN: 127 of 200 is 63.5, and 1 of 8 is 12.5
        final PlatformOverviewCounts sixtyThree = counts(MINIMUM_SAMPLE, 127, 73);
        final PlatformOverviewCounts twelve = counts(MINIMUM_SAMPLE, 1, 7);

        // WHEN
        final BigDecimal first = PlatformOverviewCalculator.approvalRate(sixtyThree, MINIMUM_SAMPLE).getPct();
        final BigDecimal second = PlatformOverviewCalculator.approvalRate(twelve, MINIMUM_SAMPLE).getPct();

        // THEN
        assertEquals(0, new BigDecimal("63.5").compareTo(first));
        assertEquals(0, new BigDecimal("12.5").compareTo(second));
    }

    @Test
    @DisplayName("With students but no resolved challenge the approval rate is NO_DATA, not zero")
    void approvalRate_noResolvedChallenges_isNoData() {
        // GIVEN
        final PlatformOverviewCounts counts = counts(MINIMUM_SAMPLE, 0, 0);

        // WHEN
        final ApprovalRateDto approval = PlatformOverviewCalculator.approvalRate(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.NO_DATA, approval.getStatus());
        assertNull(approval.getPct());
        assertNull(approval.getResolvedChallenges());
    }

    @Test
    @DisplayName("Every challenge failed is a real zero percent")
    void approvalRate_allFailed_isZeroPercent() {
        // GIVEN
        final PlatformOverviewCounts counts = counts(MINIMUM_SAMPLE, 0, 4);

        // WHEN
        final ApprovalRateDto approval = PlatformOverviewCalculator.approvalRate(counts, MINIMUM_SAMPLE);

        // THEN
        assertEquals(OverviewStatus.AVAILABLE, approval.getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(approval.getPct()));
    }

    @Test
    @DisplayName("Open alerts add up per indicator and ignore PAR-18")
    void openAlerts_someAlerts_addsThemUpPerIndicator() {
        // GIVEN: one student only, which would hide the student blocks
        final PlatformOverviewCounts counts = counts(1, 0, 0);

        // WHEN
        final OpenAlertsDto alerts = PlatformOverviewCalculator.openAlerts(counts);

        // THEN
        assertEquals(OverviewStatus.AVAILABLE, alerts.getStatus());
        assertEquals(3L, alerts.getTotal());
        assertEquals(Map.of(AlertIndicator.FAILURE_RATE, 2L, AlertIndicator.INACTIVITY_DAYS, 1L),
                alerts.getByIndicator());
    }

    @Test
    @DisplayName("No open alerts is AVAILABLE with a real zero and no indicators")
    void openAlerts_none_isAvailableWithZero() {
        // GIVEN
        final PlatformOverviewCounts counts = empty();

        // WHEN
        final OpenAlertsDto alerts = PlatformOverviewCalculator.openAlerts(counts);

        // THEN
        assertEquals(OverviewStatus.AVAILABLE, alerts.getStatus());
        assertEquals(0L, alerts.getTotal());
        assertTrue(alerts.getByIndicator().isEmpty());
    }
}

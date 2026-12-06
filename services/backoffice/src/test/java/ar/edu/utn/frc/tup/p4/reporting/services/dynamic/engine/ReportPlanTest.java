package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
class ReportPlanTest {

    private static final ReportPlan.Period PERIOD = new ReportPlan.Period(LocalDate.of(2026, 9, 1),
            LocalDate.of(2026, 9, 1), Instant.parse("2026-09-01T00:00:00Z"), Instant.parse("2026-09-02T00:00:00Z"),
            ZoneOffset.UTC);

    @Test
    @DisplayName("constructor - the plan keeps its own read-only copy of every list")
    void constructor_mutableLists_keepsReadOnlyCopies() {
        // GIVEN
        List<ReportMetric> metrics = new ArrayList<>(List.of(ReportMetric.APPROVAL_RATE));
        List<ReportDimension> groupBy = new ArrayList<>(List.of(ReportDimension.WEEK));
        List<RiskLevel> riskLevels = new ArrayList<>(List.of(RiskLevel.RED));

        // WHEN
        ReportPlan plan = new ReportPlan(metrics, groupBy, riskLevels, PERIOD);
        metrics.add(ReportMetric.XP_EARNED);
        groupBy.clear();
        riskLevels.add(RiskLevel.GREEN);

        // THEN
        assertEquals(List.of(ReportMetric.APPROVAL_RATE), plan.metrics());
        assertEquals(List.of(ReportDimension.WEEK), plan.groupBy());
        assertEquals(List.of(RiskLevel.RED), plan.riskLevels());
        assertEquals(PERIOD, plan.period());
        assertThrows(UnsupportedOperationException.class, () -> plan.metrics().add(ReportMetric.XP_EARNED));
        assertThrows(UnsupportedOperationException.class, () -> plan.groupBy().add(ReportDimension.COURSE));
        assertThrows(UnsupportedOperationException.class, () -> plan.riskLevels().add(RiskLevel.YELLOW));
    }

    @Test
    @DisplayName("constructor - a null list or period is rejected: empty lists are the way to say none")
    void constructor_nullListOrPeriod_throwsNullPointer() {
        // GIVEN
        List<ReportMetric> metrics = List.of(ReportMetric.APPROVAL_RATE);

        // WHEN / THEN
        assertThrows(NullPointerException.class, () -> new ReportPlan(metrics, null, List.of(), PERIOD));
        assertThrows(NullPointerException.class, () -> new ReportPlan(metrics, List.of(), List.of(), null));
    }
}

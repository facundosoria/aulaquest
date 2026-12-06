package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Validated definition of a dynamic report (US-15), ready to be executed.
 *
 * @param metrics executable metrics to compute, in column order
 * @param groupBy dimensions to group by, in group key order
 * @param riskLevels risk levels to keep, empty for every level
 * @param period period the activity is read from
 */
public record ReportPlan(List<ReportMetric> metrics, List<ReportDimension> groupBy, List<RiskLevel> riskLevels,
                         Period period) {

    /** Keeps a read-only copy of every list and demands the period. */
    public ReportPlan {
        metrics = List.copyOf(metrics);
        groupBy = List.copyOf(groupBy);
        riskLevels = List.copyOf(riskLevels);
        Objects.requireNonNull(period, "period");
    }

    /**
     * Period of a report, already resolved against defaults and limits.
     * @param from first day of the period, inclusive
     * @param to last day of the period, inclusive
     * @param start instant the first day starts at, inclusive
     * @param end instant the day after the last one starts at, exclusive
     * @param zone time zone days and weeks are computed in
     */
    public record Period(LocalDate from, LocalDate to, Instant start, Instant end, ZoneId zone) {
    }
}

package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.MetricRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Tells which of the metrics of a dynamic report (US-15) can be computed
 * today. A metric is executable when the engine has a strategy for it and
 * the catalog offers it; the catalog alone never enables a metric.
 */
@Component
@RequiredArgsConstructor
public class ExecutableMetrics {

    /** Metric catalog (15-T1), asked once per call. */
    private final ReportMetricAvailability availability;

    /**
     * Keeps the metrics that can be computed today.
     *
     * @param requested metrics of a definition, in column order; may be null
     * @return the executable ones, in the same order; empty when none is
     */
    public List<ReportMetric> of(final List<ReportMetric> requested) {
        if (requested == null || requested.isEmpty()) {
            return List.of();
        }
        final Set<ReportMetric> offered = availability.availableMetrics();
        return requested.stream()
                .filter(metric -> metric != null && MetricRules.ruleOf(metric).executable()
                        && offered.contains(metric))
                .toList();
    }
}

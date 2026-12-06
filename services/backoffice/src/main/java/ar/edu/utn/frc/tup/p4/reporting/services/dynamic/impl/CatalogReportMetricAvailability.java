package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.MetricAvailability;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportMetricAvailability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

// The catalog reads the state of the contracts on every call, so a contract
// that gets agreed turns its metrics available without a deploy. A metric
// the catalog does not list is not available: the adapter fails closed.
// The engine asks once per run, so a run reads the catalog a single time.
/**
 * Adapter of {@link ReportMetricAvailability} over the metric catalog of
 * US-15 (15-T1): a metric runs only when the catalog offers it today.
 */
@Component
@RequiredArgsConstructor
public class CatalogReportMetricAvailability implements ReportMetricAvailability {

    /** Catalog of the allow-list with the availability of each metric. */
    private final ReportMetricCatalogService reportMetricCatalogService;

    /**
     * {@inheritDoc}
     */
    @Override
    public Set<ReportMetric> availableMetrics() {
        Set<ReportMetric> available = EnumSet.noneOf(ReportMetric.class);
        reportMetricCatalogService.listMetrics().stream()
                .filter(info -> info.getAvailability() == MetricAvailability.AVAILABLE)
                .forEach(info -> available.add(info.getMetric()));
        return available;
    }
}

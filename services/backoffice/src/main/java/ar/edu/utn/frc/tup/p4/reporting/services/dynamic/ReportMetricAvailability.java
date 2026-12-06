package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;

import java.util.Set;

/**
 * Port the engine asks the metric catalog through (US-15), once per run.
 */
public interface ReportMetricAvailability {

    /**
     * Tells the metrics whose source contract is available today.
     *
     * @return the metrics the catalog offers as available, maybe none
     */
    Set<ReportMetric> availableMetrics();
}

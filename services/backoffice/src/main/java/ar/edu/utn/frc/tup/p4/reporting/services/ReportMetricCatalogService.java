package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;

import java.util.List;

/**
 * Use case of the metric catalog of US-15: which metrics a dynamic report
 * can compute, who supplies them and whether they can be used today.
 */
public interface ReportMetricCatalogService {

    /**
     * Lists every metric of the allow-list with its source and availability,
     * according to the state of the contracts at the moment of the request.
     *
     * @return one entry per metric, in a stable order
     */
    List<ReportMetricInfoDto> listMetrics();
}

package ar.edu.utn.frc.tup.p4.reporting.services.dynamic;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRunResponseDto;

/**
 * Use case that runs a dynamic report (US-15) from an inline definition
 * or from a saved template of the caller.
 */
public interface ReportRunService {

    /**
     * Runs the report inside the scope of the caller and pages its rows.
     *
     * @param request template or inline definition, with the page wanted
     * @return one page of rows, the unavailable metrics and the freshness
     */
    ReportRunResponseDto run(ReportRunRequestDto request);
}

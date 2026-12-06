package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.PlatformOverviewDto;

/**
 * Snapshot of the platform for the global dashboard (B3, tpi-backoffice#250):
 * risk, recent activity, approval and open alerts, aggregated only.
 */
public interface PlatformOverviewService {

    /**
     * Builds the snapshot of the platform.
     *
     * @return the snapshot, with a status per block
     */
    PlatformOverviewDto getOverview();
}

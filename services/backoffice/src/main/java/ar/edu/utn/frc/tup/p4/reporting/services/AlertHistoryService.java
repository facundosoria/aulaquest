package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertSummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertResponseDto;

/** Read-only windows used by the administrator alert panel. */
public interface AlertHistoryService {
    /**
     * Reads a window of threshold alerts.
     * @param query bounded filters and page
     * @return matching window
     */
    AlertPageDto<AlertResponseDto> alerts(AlertPageQueryDto query);

    /**
     * Reads a window of manual alerts.
     * @param query bounded filters and page
     * @return matching window
     */
    AlertPageDto<ManualAlertResponseDto> manual(AlertPageQueryDto query);

    /**
     * Counts alerts without loading entities.
     * @return tab counters
     */
    AlertSummaryDto summary();
}

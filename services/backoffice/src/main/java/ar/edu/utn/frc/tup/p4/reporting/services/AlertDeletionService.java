package ar.edu.utn.frc.tup.p4.reporting.services;

import java.util.UUID;

/** Logical removal of monitoring alerts without changing their thresholds. */
public interface AlertDeletionService {

    /**
     * Removes an alert from operational lists, preserving its stored record.
     * @param alertId monitoring alert identifier
     */
    void deleteAlert(UUID alertId);
}

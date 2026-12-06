package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;

/**
 * Number of alerts of one indicator.
 */
public interface AlertIndicatorCount {

    /**
     * Indicator of the alerts.
     *
     * @return the indicator
     */
    AlertIndicator getIndicator();

    /**
     * Alerts of that indicator.
     *
     * @return the count, at least 1
     */
    long getAlerts();
}

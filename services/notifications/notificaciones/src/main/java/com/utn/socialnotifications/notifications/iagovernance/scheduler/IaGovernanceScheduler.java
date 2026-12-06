package com.utn.socialnotifications.notifications.iagovernance.scheduler;

import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveCalibrationScanner;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveScanSummary;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily morning job that looks for draft courses about to start without an approved AI calibration
 * (G02 HU2/6, T03).
 *
 * <p>The schedule is configurable so the job can be moved or disabled per environment without a
 * code change. A failure is logged and swallowed: a scheduled run that throws would stop the whole
 * scan, and the next morning run recovers on its own because the alerts are deduplicated.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class IaGovernanceScheduler {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(IaGovernanceScheduler.class);

    /** Preventive scan. */
    private final PreventiveCalibrationScanner scanner;

    /**
     * Creates the scheduler.
     *
     * @param preventiveScanner preventive scan.
     */
    public IaGovernanceScheduler(final PreventiveCalibrationScanner preventiveScanner) {
        this.scanner = preventiveScanner;
    }

    /**
     * Runs the preventive scan every morning.
     */
    @Scheduled(cron = "${app.scheduler.ia-governance-cron:0 30 5 * * *}")
    public void runPreventiveScan() {
        LOGGER.info("Starting preventive AI calibration scan");
        try {
            PreventiveScanSummary summary = scanner.scan(Instant.now());
            LOGGER.info("Preventive AI calibration scan raised {} alert(s) over {} course(s)",
                    summary.raisedAlerts(), summary.reviewedCourses());
        } catch (RuntimeException exception) {
            LOGGER.error("Preventive AI calibration scan failed; the next run will retry", exception);
        }
    }
}

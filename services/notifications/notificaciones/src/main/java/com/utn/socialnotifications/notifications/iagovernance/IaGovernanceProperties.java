package com.utn.socialnotifications.notifications.iagovernance;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tuning of the AI-governance alerts (G02 HU2/6).
 *
 * <p>The two deviation thresholds are the two halves of PAR-14 and both must hold: the tolerance
 * is an average <b>and</b> a per-dimension cap, so a run whose average looks healthy still breaks
 * calibration when one single dimension is far off.
 *
 * @param warningWindow how long before the course start the preventive warning is raised; the
 *     story fixes it at 7 calendar days.
 * @param criticalWindow how long before the course start the notice escalates to critical; the
 *     story's optional extra fixes it at 48 hours.
 * @param deviationThreshold maximum tolerated average deviation of the periodic re-calibration, in
 *     points of the 0-100 score; PAR-14 fixes it at 5.
 * @param dimensionDeviationThreshold maximum tolerated deviation of any single evaluated
 *     dimension, in points of the 0-100 score; PAR-14 fixes it at 10.
 * @param deviationEvent event type that reports a re-calibration run of the evaluator.
 *     <b>Provisional:</b> the LLM domain names CALIBRATION_SUSPENDED in the catalogue without
 *     documenting it, so the name is configuration. Note that the notification pipeline of this
 *     same service already routes EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE on this topic under a
 *     different consumer group: naming that one here would deliver two bells for one incident.
 * @param draftCohortEvent event type that announces a cohort while it is still in DRAFT.
 *     <b>Provisional:</b> the courses domain has not published this contract yet, so the name is
 *     configuration and not a constant — see {@code docs/ia-governance-contratos-provisorios.md}.
 */
@ConfigurationProperties(prefix = "app.ia-governance")
@SuppressWarnings("PMD.CommentSize")
public record IaGovernanceProperties(
        @DefaultValue("P7D") Duration warningWindow,
        @DefaultValue("PT48H") Duration criticalWindow,
        @DefaultValue("5.0") double deviationThreshold,
        @DefaultValue("10.0") double dimensionDeviationThreshold,
        @DefaultValue("COURSE_COHORT_CREATED") String draftCohortEvent,
        @DefaultValue("CALIBRATION_SUSPENDED") String deviationEvent) {

    /** PAR-14's per-dimension cap, applied when the property is not set. */
    private static final double DEFAULT_DIMENSION_THRESHOLD = 10.0;

    /** Provisional name of the deviation event, applied when the property is not set. */
    private static final String DEFAULT_DEVIATION_EVENT = "CALIBRATION_SUSPENDED";

    /** Provisional name of the DRAFT cohort event, applied when the property is not set. */
    private static final String DEFAULT_DRAFT_COHORT_EVENT = "COURSE_COHORT_CREATED";

    /**
     * Validates the configured windows and thresholds.
     *
     * @param warningWindow preventive window.
     * @param criticalWindow critical window.
     * @param deviationThreshold tolerated average deviation.
     * @param dimensionDeviationThreshold tolerated per-dimension deviation.
     * @param draftCohortEvent event type announcing a DRAFT cohort.
     * @param deviationEvent event type reporting a re-calibration run.
     */
    public IaGovernanceProperties {
        if (warningWindow == null || criticalWindow == null) {
            throw new IllegalArgumentException("both governance windows must be configured");
        }
        if (criticalWindow.compareTo(warningWindow) > 0) {
            throw new IllegalArgumentException("criticalWindow must not be wider than warningWindow");
        }
        if (deviationThreshold < 0 || dimensionDeviationThreshold < 0) {
            throw new IllegalArgumentException("deviation thresholds must not be negative");
        }
    }

    /**
     * Builds the tuning with PAR-14's per-dimension cap and the provisional event names.
     *
     * <p>A static factory and not a second constructor: constructor binding needs exactly one
     * candidate, and a record with two constructors leaves Spring unable to choose.
     *
     * @param warningWindow preventive window.
     * @param criticalWindow critical window.
     * @param deviationThreshold tolerated average deviation.
     * @return the tuning.
     */
    public static IaGovernanceProperties withDefaults(final Duration warningWindow,
                                                      final Duration criticalWindow,
                                                      final double deviationThreshold) {
        return new IaGovernanceProperties(warningWindow, criticalWindow, deviationThreshold,
                DEFAULT_DIMENSION_THRESHOLD, DEFAULT_DRAFT_COHORT_EVENT, DEFAULT_DEVIATION_EVENT);
    }
}

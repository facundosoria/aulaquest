package com.utn.socialnotifications.notifications.iagovernance.service;

import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.AlertRecipient;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.DeviationMeasurement;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Raises the immediate alert when the periodic re-calibration reports a deviation outside the
 * tolerance of PAR-14 (G02 HU2/6 — RF-IA-32, CA2).
 *
 * <p>PAR-14 is two conditions, not one: the average deviation over the final score must stay within
 * 5 points <b>and</b> no single evaluated dimension may deviate by more than 10. Either breach
 * raises the incident, so a run that averages well while one dimension is far off is not silently
 * tolerated. A run inside both limits stores its measurement and raises nothing.
 *
 * <p>Unlike the preventive alert, repeated deviations are not deduplicated: a course may
 * legitimately deviate again on a later run, and each run is its own incident. That is also why
 * the partial unique index of V17 excludes deviation alerts.
 *
 * <p>Only the average reaches the alert row, because that is the number the projection stores. The
 * offending dimension goes to the log, and the recipient follows the deep link to the calibration
 * console, which is the owner of the per-dimension detail.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class DeviationAlertProcessor {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviationAlertProcessor.class);

    /** Alert persistence. */
    private final IaGovernanceAlertRepository alertRepository;

    /** Who gets alerted about a course. */
    private final GovernanceRecipientResolver recipientResolver;

    /** Configured tolerance. */
    private final IaGovernanceProperties governanceProperties;

    /** Bell delivery for the raised alerts. */
    private final GovernanceBellDispatcher bellDispatcher;

    /**
     * Creates the processor.
     *
     * @param alerts alert persistence.
     * @param recipients governance recipient resolution.
     * @param governance configured tolerance.
     * @param bell bell delivery for the raised alerts.
     */
    public DeviationAlertProcessor(final IaGovernanceAlertRepository alerts,
                                   final GovernanceRecipientResolver recipients,
                                   final IaGovernanceProperties governance,
                                   final GovernanceBellDispatcher bell) {
        this.alertRepository = alerts;
        this.recipientResolver = recipients;
        this.governanceProperties = governance;
        this.bellDispatcher = bell;
    }

    /**
     * Evaluates a measured average deviation, as the HTTP contract of the story reports it.
     *
     * @param course projected course, already refreshed with the measurement.
     * @param deviation measured average deviation.
     * @param reportedAt moment the evaluator finished its run.
     * @return the alerts raised, empty when the deviation is inside tolerance.
     */
    @Transactional
    public List<IaGovernanceAlert> process(final CourseIaCalibration course, final double deviation,
                                           final Instant reportedAt) {
        return process(course, DeviationMeasurement.ofAverage(deviation), reportedAt, null);
    }

    /**
     * Evaluates a measured average deviation that arrived as a consumed event.
     *
     * @param course projected course, already refreshed with the measurement.
     * @param deviation measured average deviation.
     * @param reportedAt moment the evaluator finished its run.
     * @param sourceEventId identifier of the consumed event, or null when it did not come from one.
     * @return the alerts raised, empty when the deviation is tolerated or already processed.
     */
    @Transactional
    public List<IaGovernanceAlert> process(final CourseIaCalibration course, final double deviation,
                                           final Instant reportedAt, final UUID sourceEventId) {
        return process(course, DeviationMeasurement.ofAverage(deviation), reportedAt, sourceEventId);
    }

    /**
     * Evaluates a full run of the evaluator against both halves of PAR-14 and alerts the docente
     * titular and the admins when either is breached.
     *
     * <p>A redelivery of the same event raises nothing: Kafka delivers at least once, and nobody
     * should be alerted twice for one run of the evaluator.
     *
     * @param course projected course, already refreshed with the measurement.
     * @param measurement the run as the evaluator reported it.
     * @param reportedAt moment the evaluator finished its run.
     * @param sourceEventId identifier of the consumed event, or null when it did not come from one.
     * @return the alerts raised, empty when the run is tolerated or already processed.
     */
    @Transactional
    public List<IaGovernanceAlert> process(final CourseIaCalibration course,
                                           final DeviationMeasurement measurement,
                                           final Instant reportedAt, final UUID sourceEventId) {
        double averageThreshold = governanceProperties.deviationThreshold();
        double dimensionThreshold = governanceProperties.dimensionDeviationThreshold();
        if (!measurement.exceeds(averageThreshold, dimensionThreshold)) {
            LOGGER.debug("Run for course {} is inside PAR-14: average {} of {}, dimensions within {}",
                    course.getCourseId(), measurement.averageDeviation(), averageThreshold, dimensionThreshold);
            return List.of();
        }
        if (sourceEventId != null && alertRepository.existsBySourceEventId(sourceEventId)) {
            LOGGER.debug("Event {} already produced its governance alerts; skipping redelivery", sourceEventId);
            return List.of();
        }
        List<IaGovernanceAlert> raised =
                raiseFor(course, measurement.averageDeviation(), reportedAt, sourceEventId);
        bellDispatcher.dispatchAll(raised);
        LOGGER.warn("Course {} is out of calibration tolerance: {}; {} alert(s) raised",
                course.getCourseId(), measurement.breachReason(averageThreshold, dimensionThreshold),
                raised.size());
        return raised;
    }

    /**
     * Stores one alert per recipient of the course.
     *
     * @param course affected course.
     * @param deviation average deviation to record on the alert.
     * @param reportedAt moment the evaluator finished its run.
     * @param sourceEventId identifier of the consumed event, or null.
     * @return the stored alerts.
     */
    private List<IaGovernanceAlert> raiseFor(final CourseIaCalibration course, final double deviation,
                                             final Instant reportedAt, final UUID sourceEventId) {
        List<IaGovernanceAlert> raised = new ArrayList<>();
        for (AlertRecipient recipient : recipientResolver.resolve(course)) {
            IaGovernanceAlert alert = sourceEventId == null
                    ? IaGovernanceAlert.forDeviation(
                            recipient.id(), recipient.type(), course.getCourseId(), deviation, reportedAt)
                    : IaGovernanceAlert.forDeviationFromEvent(
                            recipient.id(), recipient.type(), course.getCourseId(), deviation, reportedAt,
                            sourceEventId);
            raised.add(alertRepository.save(alert.inOrganization(course.getOrganizationId())));
        }
        return List.copyOf(raised);
    }
}

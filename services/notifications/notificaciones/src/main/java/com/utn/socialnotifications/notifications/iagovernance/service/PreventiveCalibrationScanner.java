package com.utn.socialnotifications.notifications.iagovernance.service;

import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.AlertRecipient;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Raises the preventive alert for draft courses about to start without an approved AI calibration
 * (G02 HU2/6, T03 — RF-IA-36b).
 *
 * <p>Reads the local {@code course_ia_calibration} projection instead of calling the courses or
 * calibration services: the scan must not depend on a synchronous hop to another service.
 *
 * <p>Rules implemented here:
 * <ul>
 *   <li>Only draft courses whose calibration is not approved are considered, so a course approved
 *       before entering the window is never alerted (BDD scenario 2).</li>
 *   <li>A course without a loaded start date is skipped and logged: the story asks to validate the
 *       academic calendar rather than guess.</li>
 *   <li>Inside the critical window the notice escalates to {@link GovernanceSeverity#CRITICA}; the
 *       rest of the window raises {@link GovernanceSeverity#ADVERTENCIA}.</li>
 *   <li>Recipients are the docente titular of the course plus every configured admin.</li>
 *   <li>A recipient is alerted once per course and severity, so the daily run is idempotent while
 *       the course stays inside the window.</li>
 * </ul>
 *
 * <p>The same rules run from two entry points. The daily job sweeps every course inside the window,
 * and {@link #evaluate} checks a single course the moment its calendar data arrives. Without the
 * second one, a cohort created with three days left would wait for the next morning run before
 * anybody heard about it — a quarter of the remaining time spent in silence.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PreventiveCalibrationScanner {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PreventiveCalibrationScanner.class);

    /** Projection of course calibration state. */
    private final CourseIaCalibrationRepository calibrationRepository;

    /** Alert persistence. */
    private final IaGovernanceAlertRepository alertRepository;

    /** Governance windows. */
    private final IaGovernanceProperties governanceProperties;

    /** Who gets alerted about a course, shared with the deviation processor. */
    private final GovernanceRecipientResolver recipientResolver;

    /** Bell delivery for the raised alerts. */
    private final GovernanceBellDispatcher bellDispatcher;

    /**
     * Creates the scanner.
     *
     * @param calibrations projection of course calibration state.
     * @param alerts alert persistence.
     * @param governance governance windows.
     * @param recipients governance recipient resolution.
     * @param bell bell delivery for the raised alerts.
     */
    public PreventiveCalibrationScanner(final CourseIaCalibrationRepository calibrations,
                                        final IaGovernanceAlertRepository alerts,
                                        final IaGovernanceProperties governance,
                                        final GovernanceRecipientResolver recipients,
                                        final GovernanceBellDispatcher bell) {
        this.calibrationRepository = calibrations;
        this.alertRepository = alerts;
        this.governanceProperties = governance;
        this.recipientResolver = recipients;
        this.bellDispatcher = bell;
    }

    /**
     * Scans the draft courses inside the preventive window and raises the alerts that are missing.
     *
     * @param now moment the scan runs.
     * @return summary of the run.
     */
    @Transactional
    public PreventiveScanSummary scan(final Instant now) {
        Instant warningLimit = endOfWindow(now, governanceProperties.warningWindow());
        Instant criticalLimit = endOfWindow(now, governanceProperties.criticalWindow());
        List<CourseIaCalibration> courses =
                calibrationRepository.findUncalibratedDraftsStartingBefore(now, warningLimit);

        int raised = 0;
        int skipped = 0;
        for (CourseIaCalibration course : courses) {
            PreventiveScanSummary alerted = alert(course, now, criticalLimit);
            raised += alerted.raisedAlerts();
            skipped += alerted.skippedDuplicates();
        }

        LOGGER.info("Preventive calibration scan finished: reviewed={} raised={} skippedDuplicates={}",
                courses.size(), raised, skipped);
        return new PreventiveScanSummary(courses.size(), raised, skipped);
    }

    /**
     * Evaluates one course the moment its data arrives, instead of waiting for the next daily run.
     *
     * <p>Applies exactly the same window rules as the sweep, so a course outside the window, one
     * already approved, one that is no longer a draft and one whose calendar has no start date all
     * raise nothing. Re-running it is harmless: a recipient who already got this severity is
     * counted as a duplicate and not alerted twice.
     *
     * @param course course whose projection was just refreshed.
     * @param now moment the data arrived.
     * @return summary of the evaluation.
     */
    @Transactional
    public PreventiveScanSummary evaluate(final CourseIaCalibration course, final Instant now) {
        if (!insideWindow(course, now)) {
            return new PreventiveScanSummary(0, 0, 0);
        }
        PreventiveScanSummary alerted =
                alert(course, now, endOfWindow(now, governanceProperties.criticalWindow()));
        LOGGER.info("Course {} evaluated on arrival: raised={} skippedDuplicates={}",
                course.getCourseId(), alerted.raisedAlerts(), alerted.skippedDuplicates());
        return alerted;
    }

    /**
     * Tells whether a course meets the conditions of the preventive rule right now.
     *
     * <p>Mirrors the filtering query of the sweep, including its lower bound: a course whose start
     * date already passed is not alerted, because nothing remains until a start that happened.
     *
     * @param course course to check.
     * @param now moment of the check.
     * @return true when the course needs a preventive notice.
     */
    private boolean insideWindow(final CourseIaCalibration course, final Instant now) {
        if (course.getCourseStatus() != ProjectedCourseStatus.DRAFT
                || course.getStatus() == CalibrationStatus.APROBADA) {
            return false;
        }
        Instant startsAt = course.getStartsAt();
        return startsAt != null
                && !startsAt.isBefore(now)
                && !startsAt.isAfter(endOfWindow(now, governanceProperties.warningWindow()));
    }

    /**
     * Raises the missing alerts of one course and delivers them to the bell.
     *
     * @param course course inside the window.
     * @param now moment the condition was detected.
     * @param criticalLimit upper bound of the critical window.
     * @return how many alerts were raised and how many recipients already had theirs.
     */
    private PreventiveScanSummary alert(final CourseIaCalibration course, final Instant now,
                                        final Instant criticalLimit) {
        GovernanceSeverity severity = severityFor(course, criticalLimit);
        int raised = 0;
        int skipped = 0;
        for (AlertRecipient recipient : recipientResolver.resolve(course)) {
            if (alertRepository.existsByCourseIdAndRecipientIdAndEventTypeAndSeverity(
                    course.getCourseId(), recipient.id(),
                    GovernanceEventType.CURSO_SIN_CALIBRACION, severity)) {
                skipped++;
                continue;
            }
            bellDispatcher.dispatch(alertRepository.save(IaGovernanceAlert.forMissingCalibration(
                    recipient.id(), recipient.type(), course.getCourseId(), severity, now)
                    .inOrganization(course.getOrganizationId())));
            raised++;
        }
        return new PreventiveScanSummary(1, raised, skipped);
    }

    /**
     * Resolves the last instant still inside a window, counted in calendar days.
     *
     * <p>The story speaks of "7 días corridos o menos", so the window is measured in whole days and
     * not in exact hours: a job running at dawn on 8 March must already see a course that starts at
     * any time on 15 March. Measuring 7×24 hours instead would delay the warning until the same
     * hour of the day, which is not what the rule says.
     *
     * @param now moment the scan runs.
     * @param window configured window, read in whole days.
     * @return the last instant of the last day inside the window, in UTC.
     */
    private static Instant endOfWindow(final Instant now, final Duration window) {
        return now.atZone(ZoneOffset.UTC)
                .toLocalDate()
                .plusDays(window.toDays())
                .atTime(LocalTime.MAX)
                .toInstant(ZoneOffset.UTC);
    }

    /**
     * Resolves the severity of the notice for a course.
     *
     * @param course course inside the window.
     * @param criticalLimit upper bound of the critical window.
     * @return the severity to raise.
     */
    private static GovernanceSeverity severityFor(final CourseIaCalibration course, final Instant criticalLimit) {
        if (!course.getStartsAt().isAfter(criticalLimit)) {
            return GovernanceSeverity.CRITICA;
        }
        return GovernanceSeverity.ADVERTENCIA;
    }

}

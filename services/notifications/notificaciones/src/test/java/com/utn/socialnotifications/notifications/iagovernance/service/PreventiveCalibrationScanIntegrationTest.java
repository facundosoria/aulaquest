package com.utn.socialnotifications.notifications.iagovernance.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationApproval;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

/**
 * Exercises the preventive scan against real repositories, so the filtering query itself is under
 * test and not only the branching of the service.
 */
@DataJpaTest
class PreventiveCalibrationScanIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-03-08T04:00:00Z");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");

    @Autowired
    private CourseIaCalibrationRepository calibrationRepository;

    @Autowired
    private IaGovernanceAlertRepository alertRepository;

    /** Real dispatcher over a channel with no bell wired, so delivery is a no-op here. */
    private final GovernanceBellDispatcher bellDispatcher =
            new GovernanceBellDispatcher(new InAppChannel(), new ObjectMapper(), null);

    private PreventiveCalibrationScanner scanner;

    @BeforeEach
    void setUp() {
        scanner = new PreventiveCalibrationScanner(
                calibrationRepository,
                alertRepository,
                IaGovernanceProperties.withDefaults(Duration.ofDays(7), Duration.ofHours(48), 5.0),
                new GovernanceRecipientResolver(),
                bellDispatcher);
    }

    private CourseIaCalibration course(final CalibrationStatus status,
                                       final ProjectedCourseStatus courseStatus,
                                       final Instant startsAt,
                                       final Instant approvedAt) {
        return new CourseIaCalibration(Organizations.ORG_A, UUID.randomUUID(), status, null,
                approvedAt == null ? null : new CalibrationApproval(approvedAt, DOCENTE),
                new CourseProjection(courseStatus, startsAt, DOCENTE), NOW);
    }

    @Test
    void raisesTheWarningForADraftCourseSevenDaysBeforeItStarts() {
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-03-15T04:00:00Z"), null));

        PreventiveScanSummary summary = scanner.scan(NOW);

        assertEquals(1, summary.reviewedCourses());
        assertEquals(1, summary.raisedAlerts());
        assertTrue(alertRepository.findAll().stream()
                .allMatch(alert -> alert.getSeverity() == GovernanceSeverity.ADVERTENCIA));
    }

    @Test
    void ignoresACourseApprovedBeforeEnteringTheWindow() {
        calibrationRepository.save(course(CalibrationStatus.APROBADA, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-03-15T04:00:00Z"), Instant.parse("2026-03-07T10:00:00Z")));

        PreventiveScanSummary summary = scanner.scan(NOW);

        assertEquals(0, summary.reviewedCourses());
        assertTrue(alertRepository.findAll().isEmpty());
    }

    @Test
    void ignoresACourseThatAlreadyStarted() {
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.ACTIVE,
                Instant.parse("2026-03-10T04:00:00Z"), null));

        assertEquals(0, scanner.scan(NOW).reviewedCourses());
    }

    @Test
    void ignoresACourseStartingBeyondTheWindow() {
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-04-01T04:00:00Z"), null));

        assertEquals(0, scanner.scan(NOW).reviewedCourses());
    }

    @Test
    void ignoresADraftCourseWhoseStartDateAlreadyPassed() {
        // A stale draft nobody archived, or a calendar error. Nothing "remains" until its start, so
        // the preventive rule does not apply. This is also what keeps a fresh deployment quiet: the
        // projection replays the whole course history the first time its consumer group runs.
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-01-10T04:00:00Z"), null));

        PreventiveScanSummary summary = scanner.scan(NOW);

        assertEquals(0, summary.reviewedCourses());
        assertTrue(alertRepository.findAll().isEmpty());
    }

    @Test
    void ignoresACourseWithoutAStartDateLoadedInTheCalendar() {
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                null, null));

        assertEquals(0, scanner.scan(NOW).reviewedCourses());
    }

    @Test
    void runningTheJobTwiceInTheSameWindowDoesNotDuplicateAlerts() {
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-03-15T04:00:00Z"), null));

        scanner.scan(NOW);
        PreventiveScanSummary second = scanner.scan(NOW.plus(Duration.ofDays(1)));

        assertEquals(0, second.raisedAlerts());
        assertEquals(1, second.skippedDuplicates());
        assertEquals(1, alertRepository.findAll().size());
    }

    @Test
    void escalatesWithANewRowWhenTheCourseReachesTheCriticalWindow() {
        calibrationRepository.save(course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-03-15T04:00:00Z"), null));

        scanner.scan(NOW);
        PreventiveScanSummary critical = scanner.scan(Instant.parse("2026-03-13T05:00:00Z"));

        assertEquals(1, critical.raisedAlerts());
        assertEquals(2, alertRepository.findAll().size());
        assertEquals(1, alertRepository.findAll().stream()
                .filter(alert -> alert.getSeverity() == GovernanceSeverity.CRITICA)
                .count());
    }

    @Test
    void evaluatingACohortOnArrivalAlertsWithoutWaitingForTheSweep() {
        // The case the daily job answers badly: a cohort created with three days left would stay
        // silent until the next morning run.
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                        NOW.plus(Duration.ofDays(3)), null));

        PreventiveScanSummary summary = scanner.evaluate(arriving, NOW);

        assertEquals(1, summary.raisedAlerts());
        // Three days out is still the warning: the critical window is the last 48 hours.
        assertTrue(alertRepository.findAll().stream()
                .allMatch(alert -> alert.getSeverity() == GovernanceSeverity.ADVERTENCIA));
    }

    @Test
    void aCohortBornInsideTheCriticalWindowGetsTheCriticalNoticeAndNoWarning() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                        NOW.plus(Duration.ofHours(20)), null));

        scanner.evaluate(arriving, NOW);

        // Severity is decided when the condition is evaluated, so a cohort created this late never
        // receives the courtesy warning that would have come first.
        assertEquals(1, alertRepository.findAll().size());
        assertTrue(alertRepository.findAll().stream()
                .allMatch(alert -> alert.getSeverity() == GovernanceSeverity.CRITICA));
    }

    @Test
    void evaluatingOnArrivalAndSweepingLaterDoesNotDuplicate() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                        Instant.parse("2026-03-15T04:00:00Z"), null));

        scanner.evaluate(arriving, NOW);
        PreventiveScanSummary sweep = scanner.scan(NOW);

        assertEquals(0, sweep.raisedAlerts());
        assertEquals(1, sweep.skippedDuplicates());
        assertEquals(1, alertRepository.findAll().size());
    }

    @Test
    void evaluatingACohortOutsideTheWindowRaisesNothing() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                        Instant.parse("2026-04-01T04:00:00Z"), null));

        assertEquals(0, scanner.evaluate(arriving, NOW).raisedAlerts());
        assertTrue(alertRepository.findAll().isEmpty());
    }

    @Test
    void evaluatingAnApprovedCohortRaisesNothing() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.APROBADA, ProjectedCourseStatus.DRAFT,
                        Instant.parse("2026-03-15T04:00:00Z"), Instant.parse("2026-03-07T10:00:00Z")));

        assertEquals(0, scanner.evaluate(arriving, NOW).raisedAlerts());
    }

    @Test
    void evaluatingACohortThatIsNoLongerADraftRaisesNothing() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.ACTIVE,
                        Instant.parse("2026-03-15T04:00:00Z"), null));

        assertEquals(0, scanner.evaluate(arriving, NOW).raisedAlerts());
    }

    @Test
    void evaluatingACohortWhoseStartDateIsNotDecidedYetRaisesNothing() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT, null, null));

        assertEquals(0, scanner.evaluate(arriving, NOW).raisedAlerts());
    }

    @Test
    void evaluatingACohortWhoseStartDateAlreadyPassedRaisesNothing() {
        CourseIaCalibration arriving = calibrationRepository.save(
                course(CalibrationStatus.NO_CALIBRADA, ProjectedCourseStatus.DRAFT,
                        Instant.parse("2026-01-10T04:00:00Z"), null));

        assertEquals(0, scanner.evaluate(arriving, NOW).raisedAlerts());
    }

    @Test
    void storesTheDeepLinkToTheCalibrationConsole() {
        CourseIaCalibration saved = calibrationRepository.save(
                course(CalibrationStatus.EN_PROCESO, ProjectedCourseStatus.DRAFT,
                        Instant.parse("2026-03-15T04:00:00Z"), null));

        scanner.scan(NOW);

        List<IaGovernanceAlert> alerts = alertRepository.findAll();
        assertTrue(alerts.stream().allMatch(alert ->
                alert.getTargetUrl().equals("/admin/ia-governance/calibration/" + saved.getCourseId())));
    }
}

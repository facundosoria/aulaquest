package com.utn.socialnotifications.notifications.iagovernance.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

/**
 * Covers how the two halves of the projection are kept apart: calendar data is owned by the
 * courses domain and calibration state by the AI engine, and neither source may erase the other.
 */
@DataJpaTest
class CourseCalibrationProjectionServiceTest {

    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final Instant NOW = Instant.parse("2026-03-08T04:00:00Z");
    private static final Instant STARTS = Instant.parse("2026-03-15T09:00:00Z");

    @Autowired
    private CourseIaCalibrationRepository calibrationRepository;

    private CourseCalibrationProjectionService service;

    @BeforeEach
    void setUp() {
        service = new CourseCalibrationProjectionService(calibrationRepository);
    }

    private static CourseProjection draft() {
        return new CourseProjection(ProjectedCourseStatus.DRAFT, STARTS, DOCENTE);
    }

    @Test
    void aCourseEventCreatesTheProjectionRow() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(ProjectedCourseStatus.DRAFT, stored.getCourseStatus());
        assertEquals(STARTS, stored.getStartsAt());
        assertEquals(DOCENTE, stored.getTitularDocenteId());
        assertEquals(CalibrationStatus.NO_CALIBRADA, stored.getStatus());
    }

    @Test
    void aLaterCourseEventRefreshesTheCalendarData() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);
        Instant newStart = Instant.parse("2026-04-01T09:00:00Z");

        service.projectCourse(Organizations.ORG_A, COURSE, new CourseProjection(ProjectedCourseStatus.ACTIVE, newStart, DOCENTE),
                NOW.plusSeconds(60));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(ProjectedCourseStatus.ACTIVE, stored.getCourseStatus());
        assertEquals(newStart, stored.getStartsAt());
    }

    @Test
    void aCourseEventNeverResetsAnApprovedCalibration() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);
        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, DOCENTE, NOW.plusSeconds(60));

        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW.plusSeconds(120));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertTrue(stored.isApproved(), "a course event must not undo the calibration approval");
        assertEquals(DOCENTE, stored.getApprovedByDocenteId());
    }

    @Test
    void aCalibrationUpdateNeverErasesTheCalendarData() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);

        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.EN_PROCESO, null, NOW.plusSeconds(60));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(STARTS, stored.getStartsAt(), "a calibration update must not erase the start date");
        assertEquals(DOCENTE, stored.getTitularDocenteId());
        assertEquals(ProjectedCourseStatus.DRAFT, stored.getCourseStatus());
    }

    @Test
    void approvingRecordsWhoApprovedAndWhen() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);

        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, DOCENTE, NOW.plusSeconds(60));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(CalibrationStatus.APROBADA, stored.getStatus());
        assertEquals(NOW.plusSeconds(60), stored.getApprovedAt());
        assertEquals(DOCENTE, stored.getApprovedByDocenteId());
    }

    @Test
    void movingBackFromApprovedClearsTheRecordedApproval() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);
        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, DOCENTE, NOW.plusSeconds(60));

        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.EN_PROCESO, null, NOW.plusSeconds(120));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertFalse(stored.isApproved());
        assertNull(stored.getApprovedAt(), "the row must not claim an approval that no longer holds");
        assertNull(stored.getApprovedByDocenteId());
    }

    @Test
    void aDeviationCanBeRecordedBeforeTheCalendarAnnouncesTheCourse() {
        service.recordRecalibrationResult(Organizations.ORG_A, COURSE, 8.2, NOW);

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(8.2, stored.getLastDeviationScore());
        assertNull(stored.getStartsAt(), "an unknown course must stay invisible to the preventive scan");
    }

    @Test
    void aDeviationNeverChangesTheApproval() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);
        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, DOCENTE, NOW.plusSeconds(60));

        service.recordRecalibrationResult(Organizations.ORG_A, COURSE, 8.2, NOW.plusSeconds(120));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertTrue(stored.isApproved());
        assertEquals(8.2, stored.getLastDeviationScore());
    }

    @Test
    void activatingACohortPreservesItsKnownTitular() {
        // COURSE_COHORT_ACTIVATED carries the dates but not the professor: the courses domain
        // publishes the assignment as its own event, so activation must not wipe the titular.
        service.assignTitular(Organizations.ORG_A, COURSE, DOCENTE, NOW);

        service.projectCohortCalendar(Organizations.ORG_A, COURSE, ProjectedCourseStatus.ACTIVE, STARTS, NOW.plusSeconds(60));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(DOCENTE, stored.getTitularDocenteId());
        assertEquals(ProjectedCourseStatus.ACTIVE, stored.getCourseStatus());
        assertEquals(STARTS, stored.getStartsAt());
    }

    @Test
    void assigningTheTitularPreservesTheCalendarData() {
        // PROFESSOR_ASSIGNED carries the professor but not the dates: the mirror case.
        service.projectCohortCalendar(Organizations.ORG_A, COURSE, ProjectedCourseStatus.DRAFT, STARTS, NOW);

        service.assignTitular(Organizations.ORG_A, COURSE, DOCENTE, NOW.plusSeconds(60));

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(STARTS, stored.getStartsAt());
        assertEquals(ProjectedCourseStatus.DRAFT, stored.getCourseStatus());
        assertEquals(DOCENTE, stored.getTitularDocenteId());
    }

    @Test
    void anAssignmentThatArrivesFirstCreatesTheRowWithoutCalendarData() {
        service.assignTitular(Organizations.ORG_A, COURSE, DOCENTE, NOW);

        CourseIaCalibration stored = calibrationRepository.findById(COURSE).orElseThrow();
        assertEquals(DOCENTE, stored.getTitularDocenteId());
        assertNull(stored.getStartsAt(), "a cohort with no announced date stays out of the scan");
    }

    @Test
    void anActivationNeverResetsAnApprovedCalibration() {
        service.projectCohortCalendar(Organizations.ORG_A, COURSE, ProjectedCourseStatus.DRAFT, STARTS, NOW);
        service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, DOCENTE, NOW.plusSeconds(60));

        service.projectCohortCalendar(Organizations.ORG_A, COURSE, ProjectedCourseStatus.ACTIVE, STARTS, NOW.plusSeconds(120));

        assertTrue(calibrationRepository.findById(COURSE).orElseThrow().isApproved());
    }

    @Test
    void readingAnUnknownCourseAnswersNotFound() {
        assertThrows(ApiException.class, () -> service.findByCourseId(Organizations.ORG_A, UUID.randomUUID()));
    }

    @Test
    void readingAKnownCourseReturnsItsProjection() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);

        assertEquals(COURSE, service.findByCourseId(Organizations.ORG_A, COURSE).getCourseId());
    }

    @Test
    void anApprovalWithoutDocenteIsRejected() {
        service.projectCourse(Organizations.ORG_A, COURSE, draft(), NOW);

        assertThrows(NullPointerException.class,
                () -> service.recordCalibrationStatus(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, null, NOW));
    }
}

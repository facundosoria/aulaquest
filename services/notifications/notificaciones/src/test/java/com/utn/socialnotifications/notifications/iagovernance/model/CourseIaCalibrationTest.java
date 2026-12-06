package com.utn.socialnotifications.notifications.iagovernance.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CourseIaCalibrationTest {

    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID DOCENTE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant NOW = Instant.parse("2026-03-05T10:00:00Z");
    private static final Instant STARTS = Instant.parse("2026-03-15T09:00:00Z");

    private static CourseProjection draftProjection() {
        return new CourseProjection(ProjectedCourseStatus.DRAFT, STARTS, DOCENTE);
    }

    private CourseIaCalibration draftPendingCalibration() {
        return new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.NO_CALIBRADA, null, null,
                draftProjection(), NOW);
    }

    @Test
    void approvedCalibrationRequiresWhoApprovedItAndWhen() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.APROBADA, null, null,
                        draftProjection(), NOW));
        assertTrue(error.getMessage().contains("APROBADA"));
    }

    @Test
    void anApprovalIsNeverHalfFilled() {
        assertThrows(NullPointerException.class, () -> new CalibrationApproval(null, DOCENTE));
        assertThrows(NullPointerException.class, () -> new CalibrationApproval(NOW, null));
    }

    @Test
    void approvingRecordsDocenteAndTimestamp() {
        CourseIaCalibration calibration = draftPendingCalibration();
        Instant approvedAt = Instant.parse("2026-03-07T11:00:00Z");

        calibration.approve(DOCENTE, approvedAt);

        assertTrue(calibration.isApproved());
        assertEquals(DOCENTE, calibration.getApprovedByDocenteId());
        assertEquals(approvedAt, calibration.getApprovedAt());
        assertEquals(approvedAt, calibration.getUpdatedAt());
    }

    @Test
    void recordingADeviationKeepsTheApproval() {
        CourseIaCalibration calibration = draftPendingCalibration();
        calibration.approve(DOCENTE, Instant.parse("2026-03-07T11:00:00Z"));

        calibration.recordDeviation(8.2, Instant.parse("2026-03-20T03:00:00Z"));

        assertTrue(calibration.isApproved());
        assertEquals(8.2, calibration.getLastDeviationScore());
        assertEquals(Instant.parse("2026-03-20T03:00:00Z"), calibration.getUpdatedAt());
    }

    @Test
    void rejectsNegativeDeviationScore() {
        assertThrows(IllegalArgumentException.class,
                () -> new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.EN_PROCESO, -1.0, null,
                        draftProjection(), NOW));
        assertThrows(IllegalArgumentException.class,
                () -> draftPendingCalibration().recordDeviation(-0.5, NOW));
    }

    @Test
    void draftAndApprovalFlagsReflectTheProjectedState() {
        CourseIaCalibration calibration = draftPendingCalibration();

        assertTrue(calibration.isDraft());
        assertFalse(calibration.isApproved());
    }

    @Test
    void anActiveCourseIsNotDraft() {
        CourseIaCalibration calibration = new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.NO_CALIBRADA,
                null, null, new CourseProjection(ProjectedCourseStatus.ACTIVE, STARTS, DOCENTE), NOW);

        assertFalse(calibration.isDraft());
    }

    @Test
    void keepsTheProjectedCalendarData() {
        CourseIaCalibration calibration = draftPendingCalibration();

        assertEquals(STARTS, calibration.getStartsAt());
        assertEquals(DOCENTE, calibration.getTitularDocenteId());
    }

    @Test
    void acceptsACourseWhoseCalendarDataIsNotLoadedYet() {
        CourseIaCalibration calibration = new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.NO_CALIBRADA,
                null, null, new CourseProjection(ProjectedCourseStatus.DRAFT, null, null), NOW);

        assertTrue(calibration.isDraft());
        assertEquals(null, calibration.getStartsAt());
    }

    @Test
    void rejectsMissingMandatoryFields() {
        assertThrows(NullPointerException.class, () -> new CourseIaCalibration(Organizations.ORG_A, null,
                CalibrationStatus.NO_CALIBRADA, null, null, draftProjection(), NOW));
        assertThrows(NullPointerException.class, () -> new CourseIaCalibration(Organizations.ORG_A, COURSE,
                null, null, null, draftProjection(), NOW));
        assertThrows(NullPointerException.class, () -> new CourseIaCalibration(Organizations.ORG_A, COURSE,
                CalibrationStatus.NO_CALIBRADA, null, null, null, NOW));
        assertThrows(NullPointerException.class, () -> new CourseProjection(null, STARTS, DOCENTE));
        assertThrows(NullPointerException.class, () -> new CourseIaCalibration(Organizations.ORG_A, COURSE,
                CalibrationStatus.NO_CALIBRADA, null, null, draftProjection(), null));
    }
}

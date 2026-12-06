package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CohortAiRulesTest {

    @Test
    void detectsTurningAiOn() {
        CourseCohort cohort = cohort(false, CalibrationStatus.PENDING);

        assertTrue(CohortAiRules.isTurningOn(cohort, true));
        assertFalse(CohortAiRules.isTurningOn(cohort, null));
        assertFalse(CohortAiRules.isTurningOn(cohort, false));
    }

    @Test
    void detectsTurningAiOff() {
        CourseCohort cohort = cohort(true, CalibrationStatus.APPROVED);

        assertTrue(CohortAiRules.isTurningOff(cohort, false));
        assertFalse(CohortAiRules.isTurningOff(cohort, null));
        assertFalse(CohortAiRules.isTurningOff(cohort, true));
    }

    @Test
    void enablingClearsAPendingRequest() {
        CourseCohort cohort = cohort(false, CalibrationStatus.APPROVED);
        CohortAiRules.requestAi(cohort, UUID.randomUUID(), Instant.now());

        CohortAiRules.enable(cohort);

        assertTrue(cohort.isAiEnabled());
        assertNull(cohort.getAiRequestedAt());
        assertNull(cohort.getAiRequestedBy());
    }

    @Test
    void detectsCancellingAPendingRequest() {
        CourseCohort cohort = cohort(false, CalibrationStatus.PENDING);
        CohortAiRules.requestAi(cohort, UUID.randomUUID(), Instant.now());

        assertTrue(CohortAiRules.isTurningOff(cohort, false));
    }

    @Test
    void disablingCancelsAPendingRequest() {
        CourseCohort cohort = cohort(true, CalibrationStatus.APPROVED);
        UUID requester = UUID.randomUUID();
        CohortAiRules.requestAi(cohort, requester, Instant.now());

        CohortAiRules.disable(cohort);

        assertFalse(cohort.isAiEnabled());
        assertNull(cohort.getAiRequestedAt());
        assertNull(cohort.getAiRequestedBy());
    }

    @Test
    void requestingKeepsAiOffAndRecordsTheTeacher() {
        CourseCohort cohort = cohort(false, CalibrationStatus.PENDING);
        UUID requester = UUID.randomUUID();
        Instant now = Instant.now();

        CohortAiRules.requestAi(cohort, requester, now);

        assertFalse(cohort.isAiEnabled());
        assertEquals(CalibrationStatus.PENDING, cohort.getCalibrationStatus());
        assertNotNull(cohort.getAiRequestedAt());
        assertTrue(cohort.getAiRequestedBy().equals(requester));
    }

    @Test
    void aPendingRequestStillCountsAsTurningOnSoTheCalibrationIsCheckedAgain() {
        CourseCohort cohort = cohort(false, CalibrationStatus.PENDING);
        CohortAiRules.requestAi(cohort, UUID.randomUUID(), Instant.now());

        assertTrue(CohortAiRules.isTurningOn(cohort, true));
    }

    @Test
    void requestingAgainKeepsTheOriginalRequest() {
        CourseCohort cohort = cohort(false, CalibrationStatus.PENDING);
        UUID firstTeacher = UUID.randomUUID();
        Instant firstAt = Instant.parse("2026-10-20T18:00:00Z");
        CohortAiRules.requestAi(cohort, firstTeacher, firstAt);

        CohortAiRules.requestAi(cohort, UUID.randomUUID(), firstAt.plusSeconds(60));

        assertEquals(firstAt, cohort.getAiRequestedAt());
        assertEquals(firstTeacher, cohort.getAiRequestedBy());
    }

    private CourseCohort cohort(boolean aiEnabled, CalibrationStatus calibration) {
        CourseCohort cohort = new CourseCohort();
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setAiEnabled(aiEnabled);
        cohort.setCalibrationStatus(calibration);
        return cohort;
    }
}

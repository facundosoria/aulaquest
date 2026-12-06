package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the JPQL filtering in {@link CourseCohortRepository#findForCalibrationReconcileAfter}.
 */
@SpringBootTest
@Transactional
@SuppressWarnings("PMD.CommentSize")
class CourseCohortRepositoryTest {

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    private CourseBase courseBase;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN-TEST", true));
        courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Materia Test", "Desc"));
    }

    private CourseCohort createCohort() {
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.now(), LocalDate.now().plusMonths(3));
        cohort.setStatus(CohortStatus.DRAFT);
        cohort.setActive(true);
        return cohort;
    }

    @Test
    void excludesCohortsWithoutAiAndWithoutCalibrationRequest() {
        CourseCohort cohort = createCohort();
        cohort.setAiEnabled(false);
        cohort.setAiRequestedAt(null);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        CourseCohort saved = courseCohortRepository.save(cohort);

        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        List<CourseCohort> result = courseCohortRepository.findForCalibrationReconcileAfter(
                CohortStatus.ARCHIVED, CalibrationStatus.PENDING, cutoff, null, PageRequest.of(0, 50));

        assertFalse(result.stream().anyMatch(c -> c.getId().equals(saved.getId())));
    }

    @Test
    void excludesCohortsWithResolvedCalibration() {
        CourseCohort approved = createCohort();
        approved.setAiEnabled(true);
        approved.setAiRequestedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        approved.setCalibrationStatus(CalibrationStatus.APPROVED);
        CourseCohort savedApproved = courseCohortRepository.save(approved);

        CourseCohort rejected = createCohort();
        rejected.setAiEnabled(true);
        rejected.setAiRequestedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        rejected.setCalibrationStatus(CalibrationStatus.REJECTED);
        CourseCohort savedRejected = courseCohortRepository.save(rejected);

        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        List<CourseCohort> result = courseCohortRepository.findForCalibrationReconcileAfter(
                CohortStatus.ARCHIVED, CalibrationStatus.PENDING, cutoff, null, PageRequest.of(0, 50));

        assertFalse(result.stream().anyMatch(c -> c.getId().equals(savedApproved.getId())));
        assertFalse(result.stream().anyMatch(c -> c.getId().equals(savedRejected.getId())));
    }

    @Test
    void includesPendingCohortWithAiRequestNeverChecked() {
        CourseCohort cohort = createCohort();
        cohort.setAiEnabled(false);
        cohort.setAiRequestedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        cohort.setCalibrationCheckedAt(null);
        CourseCohort saved = courseCohortRepository.save(cohort);

        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        List<CourseCohort> result = courseCohortRepository.findForCalibrationReconcileAfter(
                CohortStatus.ARCHIVED, CalibrationStatus.PENDING, cutoff, null, PageRequest.of(0, 50));

        assertTrue(result.stream().anyMatch(c -> c.getId().equals(saved.getId())));
    }

    @Test
    void respectsCutoffIntervalForSpacedPolling() {
        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);

        CourseCohort dueCohort = createCohort();
        dueCohort.setAiEnabled(false);
        dueCohort.setAiRequestedAt(Instant.now().minus(2, ChronoUnit.HOURS));
        dueCohort.setCalibrationStatus(CalibrationStatus.PENDING);
        dueCohort.setCalibrationCheckedAt(cutoff.minus(5, ChronoUnit.MINUTES));
        CourseCohort savedDue = courseCohortRepository.save(dueCohort);

        CourseCohort recentCohort = createCohort();
        recentCohort.setAiEnabled(false);
        recentCohort.setAiRequestedAt(Instant.now().minus(2, ChronoUnit.HOURS));
        recentCohort.setCalibrationStatus(CalibrationStatus.PENDING);
        recentCohort.setCalibrationCheckedAt(cutoff.plus(10, ChronoUnit.MINUTES));
        CourseCohort savedRecent = courseCohortRepository.save(recentCohort);

        List<CourseCohort> result = courseCohortRepository.findForCalibrationReconcileAfter(
                CohortStatus.ARCHIVED, CalibrationStatus.PENDING, cutoff, null, PageRequest.of(0, 50));

        assertTrue(result.stream().anyMatch(c -> c.getId().equals(savedDue.getId())));
        assertFalse(result.stream().anyMatch(c -> c.getId().equals(savedRecent.getId())));
    }

    @Test
    void includesSuspendedCohortWithAiEnabledAsSafetyNet() {
        CourseCohort suspended = createCohort();
        suspended.setAiEnabled(true);
        suspended.setAiRequestedAt(null);
        suspended.setCalibrationStatus(CalibrationStatus.PENDING);
        suspended.setCalibrationCheckedAt(null);
        CourseCohort saved = courseCohortRepository.save(suspended);

        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        List<CourseCohort> result = courseCohortRepository.findForCalibrationReconcileAfter(
                CohortStatus.ARCHIVED, CalibrationStatus.PENDING, cutoff, null, PageRequest.of(0, 50));

        assertTrue(result.stream().anyMatch(c -> c.getId().equals(saved.getId())));
    }

    @Test
    void excludesArchivedOrInactiveCohorts() {
        CourseCohort archived = createCohort();
        archived.setStatus(CohortStatus.ARCHIVED);
        archived.setAiRequestedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        archived.setCalibrationStatus(CalibrationStatus.PENDING);
        CourseCohort savedArchived = courseCohortRepository.save(archived);

        CourseCohort inactive = createCohort();
        inactive.setActive(false);
        inactive.setAiRequestedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        inactive.setCalibrationStatus(CalibrationStatus.PENDING);
        CourseCohort savedInactive = courseCohortRepository.save(inactive);

        Instant cutoff = Instant.now().minus(30, ChronoUnit.MINUTES);
        List<CourseCohort> result = courseCohortRepository.findForCalibrationReconcileAfter(
                CohortStatus.ARCHIVED, CalibrationStatus.PENDING, cutoff, null, PageRequest.of(0, 50));

        assertFalse(result.stream().anyMatch(c -> c.getId().equals(savedArchived.getId())));
        assertFalse(result.stream().anyMatch(c -> c.getId().equals(savedInactive.getId())));
    }

    @Test
    void findByActiveTrueEagerlyFetchesCourseBase() {
        CourseCohort cohort = createCohort();
        cohort.setStatus(CohortStatus.ACTIVE);
        CourseCohort saved = courseCohortRepository.save(cohort);

        var page = courseCohortRepository.findByActiveTrue(PageRequest.of(0, 10));

        assertTrue(page.stream().anyMatch(c -> c.getId().equals(saved.getId())));
        var found = page.stream().filter(c -> c.getId().equals(saved.getId())).findFirst().orElseThrow();
        assertEquals("Materia Test", found.getCourseBase().getName());
    }

    @Test
    void findByActiveTrueAndStatusEagerlyFetchesCourseBase() {
        CourseCohort cohort = createCohort();
        cohort.setStatus(CohortStatus.ACTIVE);
        CourseCohort saved = courseCohortRepository.save(cohort);

        var page = courseCohortRepository.findByActiveTrueAndStatus(CohortStatus.ACTIVE, PageRequest.of(0, 10));

        assertTrue(page.stream().anyMatch(c -> c.getId().equals(saved.getId())));
        var found = page.stream().filter(c -> c.getId().equals(saved.getId())).findFirst().orElseThrow();
        assertEquals("Materia Test", found.getCourseBase().getName());
    }

    @Test
    void findByActiveTrueIncludesCohortsWithInactiveCourseBase() {
        Institution institution = institutionRepository.save(new Institution("UTN-INACTIVE-" + UUID.randomUUID(), true));
        CourseBase inactiveBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Materia Inactiva", "Desc"));
        inactiveBase.deactivate();
        courseBaseRepository.save(inactiveBase);

        CourseCohort cohort = new CourseCohort(inactiveBase, LocalDate.now(), LocalDate.now().plusMonths(3));
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);
        CourseCohort saved = courseCohortRepository.save(cohort);

        var page = courseCohortRepository.findByActiveTrue(PageRequest.of(0, 10));

        assertTrue(page.stream().anyMatch(c -> c.getId().equals(saved.getId())));
    }
}

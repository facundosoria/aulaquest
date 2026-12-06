package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Completes the legajo of the enrollments that have none, reading it from Users, on a real database. */
@SpringBootTest
class StudentNumberBackfillServiceIntegrationTest {

    @Autowired
    private StudentNumberBackfillService backfill;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort created = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = cohortRepository.save(created);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private Enrollment enrollment(String studentNumber) {
        return enrollmentRepository.save(Enrollment.createFromRoster(cohort, UUID.randomUUID(), studentNumber));
    }

    private String legajoOf(Enrollment enrollment) {
        return enrollmentRepository.findById(enrollment.getId()).orElseThrow().getStudentNumber();
    }

    // Users answers with the given legajo for each account it knows, and found=false for the rest.
    private void usersKnow(Map<UUID, String> legajos) {
        when(usersProfileClient.fetchRosterByIds(anyCollection(), eq(TestOrganization.ID)))
                .thenAnswer(invocation -> {
                    Collection<UUID> ids = invocation.getArgument(0);
                    return ids.stream()
                            .map(id -> legajos.containsKey(id)
                                    ? new UserRosterByIdDto(id, true, null, null, null, legajos.get(id))
                                    : new UserRosterByIdDto(id, false, null, null, null, null))
                            .toList();
                });
    }

    @Test
    void storesTheLegajoUsersKnowsForAnEnrollmentWithoutOne() {
        Enrollment missing = enrollment(null);
        Enrollment blank = enrollment("  ");
        usersKnow(Map.of(missing.getStudentId(), "L-1", blank.getStudentId(), " L-2 "));

        int filled = backfill.backfill();

        assertEquals(2, filled);
        assertEquals("L-1", legajoOf(missing));
        assertEquals("L-2", legajoOf(blank));
    }

    @Test
    void neverReplacesALegajoTheEnrollmentAlreadyHas() {
        Enrollment withLegajo = enrollment("R-1");
        usersKnow(Map.of(withLegajo.getStudentId(), "L-9"));

        assertEquals(0, backfill.backfill());

        assertEquals("R-1", legajoOf(withLegajo));
        verify(usersProfileClient, never()).fetchRosterByIds(any(), any());
    }

    @Test
    void leavesAnEnrollmentWhoseAccountHasNoLegajoOrIsUnknown() {
        Enrollment noLegajo = enrollment(null);
        Enrollment unknown = enrollment(null);
        Enrollment tooLong = enrollment(null);
        usersKnow(Map.of(noLegajo.getStudentId(), "",
                tooLong.getStudentId(), "9".repeat(Enrollment.MAX_STUDENT_NUMBER_LENGTH + 1)));

        assertEquals(0, backfill.backfill());

        assertNull(legajoOf(noLegajo));
        assertNull(legajoOf(unknown));
        assertNull(legajoOf(tooLong));
    }

    @Test
    void skipsTheEnrollmentsThatAreNoLongerActive() {
        Enrollment withdrawn = enrollment(null);
        withdrawn.deactivate();
        enrollmentRepository.save(withdrawn);
        usersKnow(Map.of(withdrawn.getStudentId(), "L-1"));

        assertEquals(0, backfill.backfill());

        assertNull(legajoOf(withdrawn));
    }

    @Test
    void walksEveryPageOfEnrollmentsWithoutLegajo() {
        List<Enrollment> enrollments = java.util.stream.IntStream
                .range(0, StudentNumberBackfillService.PAGE_SIZE + 1)
                .mapToObj(index -> enrollment(null)).toList();
        Map<UUID, String> legajos = new java.util.HashMap<>();
        for (int index = 0; index < enrollments.size(); index++) {
            legajos.put(enrollments.get(index).getStudentId(), "L-" + index);
        }
        usersKnow(legajos);

        assertEquals(enrollments.size(), backfill.backfill());

        for (Enrollment enrollment : enrollments) {
            assertEquals(legajos.get(enrollment.getStudentId()), legajoOf(enrollment));
        }
    }

    @Test
    void leavesTheRowsForTheNextPassWhenUsersDoesNotAnswer() {
        Enrollment missing = enrollment(null);
        when(usersProfileClient.fetchRosterByIds(anyCollection(), eq(TestOrganization.ID)))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Users service is not available"));

        assertEquals(0, backfill.backfill());

        assertNull(legajoOf(missing));
    }
}

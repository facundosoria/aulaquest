package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortActivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationDueNotifier;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest
@Transactional
class CourseCohortsApiControllerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private OutboxEventPublisher eventPublisher;

    // Keeps the async calibration due event away from the publisher verified by other tests.
    @MockitoBean
    private CalibrationDueNotifier calibrationDue;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = buildMockMvcForRole("GESTOR");
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @Test
    void allowsProfessorToCreateACourseCohort() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", null));

        buildMockMvcForRole("PROFESSOR").perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId(), USER_ID)))
                .andExpect(status().isCreated());
    }

    @Test
    void allowsProfessorToCreateACourseCohortWithoutExplicitProfessor() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", null));

        buildMockMvcForRole("PROFESSOR").perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId(), USER_ID)))
                .andExpect(status().isCreated());

        CourseCohort saved = courseCohortRepository.findAll().get(0);
        assertEquals(1, saved.getProfessors().size());
        assertEquals(UUID.fromString(USER_ID), saved.getProfessors().get(0).getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, saved.getProfessors().get(0).getRole());
    }

    @Test
    void allowsGestorToCreateACourseCohortWithoutExplicitProfessor() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", null));

        buildMockMvcForRole("GESTOR").perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId())))
                .andExpect(status().isCreated());

        CourseCohort saved = courseCohortRepository.findAll().get(0);
        assertEquals(1, saved.getProfessors().size());
        assertEquals(UUID.fromString(USER_ID), saved.getProfessors().get(0).getProfessorId());
        assertEquals(CohortProfessorRole.GESTOR, saved.getProfessors().get(0).getRole());
    }

    @Test
    void rejectsRolesOtherThanGestorOrProfessor() throws Exception {
        buildMockMvcForRole("STUDENT").perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentSeesTheCohortsHeIsEnrolledInWithoutStaffData() throws Exception {
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = persistCohort();
        persistEnrollment(cohort, studentId, EnrollmentStatus.VALIDATED);

        clientFor(studentId, "STUDENT").perform(get("/api/course/course-cohorts/me")
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.content[0].course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.content[0].status", is("ACTIVE")))
                .andExpect(jsonPath("$.content[0].invitation_code").doesNotExist())
                .andExpect(jsonPath("$.content[0].professor_role").doesNotExist());
    }

    @Test
    void studentDoesNotSeeCohortsOfOtherStudentsOrRejectedEnrollments() throws Exception {
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = persistCohort();
        persistEnrollment(cohort, UUID.randomUUID(), EnrollmentStatus.VALIDATED);
        persistEnrollment(cohort, studentId, EnrollmentStatus.REJECTED);

        clientFor(studentId, "STUDENT").perform(get("/api/course/course-cohorts/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(0)))
                .andExpect(jsonPath("$.content.length()", is(0)));
    }

    @Test
    void studentFiltersHisCohortsByCohortStatus() throws Exception {
        UUID studentId = UUID.randomUUID();
        persistEnrollment(persistCohort(), studentId, EnrollmentStatus.PENDING);

        clientFor(studentId, "STUDENT").perform(get("/api/course/course-cohorts/me")
                        .param("status", "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(0)));
    }

    @Test
    void studentFiltersHisCohortsBySearchTerm() throws Exception {
        UUID studentId = UUID.randomUUID();
        CourseCohort mathCohort = persistCohort("Matematica Discreta");
        CourseCohort progCohort = persistCohort("Programacion IV");
        persistEnrollment(mathCohort, studentId, EnrollmentStatus.VALIDATED);
        persistEnrollment(progCohort, studentId, EnrollmentStatus.VALIDATED);

        clientFor(studentId, "STUDENT").perform(get("/api/course/course-cohorts/me")
                        .param("search", "mate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(mathCohort.getId().toString())));

        clientFor(studentId, "STUDENT").perform(get("/api/course/course-cohorts/me")
                        .param("search", "nonexistent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(0)));
    }

    @Test
    void getsACourseCohortById() throws Exception {
        CourseCohort cohort = persistCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{id}", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.status", is("ACTIVE")));
    }

    @Test
    void serviceGetsCourseCohortByIdWithCourseBaseNameAndProfessor() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);
        // Leaves the course base as an uninitialized proxy, as outside the test transaction.
        entityManager.flush();
        entityManager.clear();

        serviceClientWithScope("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/{id}", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.professor_id", is(professorId.toString())));
    }

    @Test
    void studentAssignedAsProfessorSeesTheCohortsHeTeaches() throws Exception {
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = persistCohort();
        cohort.setInvitationCode("INV-TEST-123");
        courseCohortRepository.save(cohort);
        assignProfessor(cohort, studentId, CohortProfessorRole.PROFESSOR);

        clientFor(studentId, "STUDENT").perform(get("/api/course/course-cohorts/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].professor_role", is("PROFESSOR")))
                .andExpect(jsonPath("$.content[0].invitation_code", is("INV-TEST-123")));
    }

    @Test
    void professorStillSeesTheCohortsHeTeaches() throws Exception {
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);

        clientFor(professorId, "PROFESSOR").perform(get("/api/course/course-cohorts/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].professor_role", is("PROFESSOR")));
    }

    @Test
    void professorFiltersHisCohortsBySearchTerm() throws Exception {
        UUID professorId = UUID.randomUUID();
        CourseCohort mathCohort = persistCohort("Matematica Discreta");
        CourseCohort progCohort = persistCohort("Programacion IV");
        assignProfessor(mathCohort, professorId, CohortProfessorRole.PROFESSOR);
        assignProfessor(progCohort, professorId, CohortProfessorRole.PROFESSOR);

        clientFor(professorId, "PROFESSOR").perform(get("/api/course/course-cohorts/me")
                        .param("search", "program"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(progCohort.getId().toString())));
    }

    @Test
    void rejectsUnknownRoleOnMyCohorts() throws Exception {
        buildMockMvcForRole("VISITOR").perform(get("/api/course/course-cohorts/me"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminListsEveryCohortForTheBackofficeSelector() throws Exception {
        CourseCohort first = persistCohort();
        CourseCohort second = persistCohort();

        clientFor(UUID.randomUUID(), "ADMIN").perform(get("/api/course/course-cohorts/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.content[0].id", is(first.getId().toString())))
                .andExpect(jsonPath("$.content[0].course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.content[0].status", is("ACTIVE")))
                .andExpect(jsonPath("$.content[0].invitation_code").doesNotExist())
                .andExpect(jsonPath("$.content[0].professor_role").doesNotExist())
                .andExpect(jsonPath("$.content[1].id", is(second.getId().toString())));
    }

    @Test
    void adminFiltersEveryCohortByStatus() throws Exception {
        persistCohort();
        CourseCohort archived = persistCohort();
        archived.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(archived);

        clientFor(UUID.randomUUID(), "ADMIN").perform(get("/api/course/course-cohorts/me")
                        .param("status", "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(archived.getId().toString())));
    }

    @Test
    void adminFiltersEveryCohortBySearchTerm() throws Exception {
        CourseCohort mathCohort = persistCohort("Matematica Discreta");
        CourseCohort progCohort = persistCohort("Programacion IV");

        clientFor(UUID.randomUUID(), "ADMIN").perform(get("/api/course/course-cohorts/me")
                        .param("search", "discreta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(mathCohort.getId().toString())));
    }

    @Test
    void adminGetsACourseCohortById() throws Exception {
        CourseCohort cohort = persistCohort();

        clientFor(UUID.randomUUID(), "ADMIN")
                .perform(get("/api/course/course-cohorts/{id}", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")));
    }

    @Test
    void rejectsOrganizationAdminCreatingACourseCohortAsDevelopDoes() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        UUID organizationId = UUID.randomUUID();
        CourseBase courseBase = courseBaseRepository.save(new CourseBase(
                institution, null, "Programación IV", null, null, null, organizationId));
        MockMvc organizationAdmin = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Organization-Id", organizationId.toString()))
                .build();

        organizationAdmin.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId())))
                .andExpect(status().isForbidden());

        assertEquals(0, courseCohortRepository.count());
    }

    /**
     * Creates a secured MockMvc client that simulates a role received from the gateway.
     *
     * @param role role included by the gateway in the request headers
     * @return configured MockMvc client
     */
    private MockMvc buildMockMvcForRole(String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", role))
                .build();
    }

    @Test
    void createsAnActiveCohortInDraftStatusForAnActiveCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", "Descripción"));
        UUID professorId = UUID.randomUUID();

        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId(), professorId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.course_base_id", is(courseBase.getId().toString())))
                .andExpect(jsonPath("$.course_base_name", is("Programación IV")))
                .andExpect(jsonPath("$.status", is("DRAFT")))
                .andExpect(jsonPath("$.is_active", is(true)))
                .andExpect(jsonPath("$.invitation_code").value(nullValue()))
                .andExpect(jsonPath("$.course_cohort_origin_id").value(nullValue()))
                .andExpect(jsonPath("$.professor_id", is(professorId.toString())))
                .andExpect(jsonPath("$.start_date", is("2027-04-01")))
                .andExpect(jsonPath("$.end_date", is("2027-07-31")))
                .andExpect(jsonPath("$.created_at", notNullValue()));

        assertEquals(1, courseCohortRepository.count());
        CourseCohort savedCohort = courseCohortRepository.findAll().get(0);
        assertNotNull(savedCohort.getId());
        assertEquals(courseBase.getId(), savedCohort.getCourseBase().getId());
        assertEquals(CohortStatus.DRAFT, savedCohort.getStatus());
        assertTrue(savedCohort.isActive());
        assertNull(savedCohort.getInvitationCode());
        assertNull(savedCohort.getOrigin());
        verify(calibrationDue).notifyIfDue(argThat(cohort -> savedCohort.getId().equals(cohort.getId())));
    }

    @Test
    void createsCohortWithProfessorAssignment() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", "Descripción"));
        UUID professorId = UUID.randomUUID();

        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId(), professorId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.course_base_id", is(courseBase.getId().toString())))
                .andExpect(jsonPath("$.course_base_name", is("Programación IV")))
                .andExpect(jsonPath("$.professor_id", is(professorId.toString())))
                .andExpect(jsonPath("$.status", is("DRAFT")))
                .andExpect(jsonPath("$.is_active", is(true)))
                .andExpect(jsonPath("$.invitation_code").value(nullValue()))
                .andExpect(jsonPath("$.course_cohort_origin_id").value(nullValue()))
                .andExpect(jsonPath("$.start_date", is("2027-04-01")))
                .andExpect(jsonPath("$.end_date", is("2027-07-31")))
                .andExpect(jsonPath("$.created_at", notNullValue()));

        assertEquals(1, courseCohortRepository.count());
        CourseCohort savedCohort = courseCohortRepository.findAll().get(0);
        assertEquals(CohortStatus.DRAFT, savedCohort.getStatus());
        assertEquals(2, savedCohort.getProfessors().size());
        assertTrue(savedCohort.getProfessors().stream().anyMatch(p -> professorId.equals(p.getProfessorId())));
        assertTrue(savedCohort.getProfessors().stream().anyMatch(p -> UUID.fromString(USER_ID).equals(p.getProfessorId())));
    }

    @Test
    void rejectsCreationWhenCourseBaseDoesNotExist() throws Exception {
        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")))
                .andExpect(jsonPath("$.message", containsString("Course Base not found")));

        assertEquals(0, courseCohortRepository.count());
    }

    @Test
    void rejectsCreationWhenCourseBaseIsInactive() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = TestOrganization.courseBase(institution, "Inactivo", null);
        courseBase.deactivate();
        courseBase = courseBaseRepository.save(courseBase);

        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-07-31"
                                }
                                """.formatted(courseBase.getId(), UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")));

        assertEquals(0, courseCohortRepository.count());
    }

    @Test
    void rejectsCreationWhenDatesAreInconsistent() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", null));

        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2026-07-31",
                                  "end_date": "2026-04-01"
                                }
                                """.formatted(courseBase.getId(), UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));

        assertEquals(0, courseCohortRepository.count());
    }

    @Test
    void rejectsCreationWhenStartDateEqualsEndDate() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", null));

        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "professor_id": "%s",
                                  "start_date": "2027-04-01",
                                  "end_date": "2027-04-01"
                                }
                                """.formatted(courseBase.getId(), UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));

        assertEquals(0, courseCohortRepository.count());
    }

    private CourseCohort persistCohort() {
        return persistCohort("Programacion IV");
    }

    private CourseCohort persistCohort(String courseName) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, courseName, "Descripcion"));
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        return courseCohortRepository.save(cohort);
    }

    private void assignProfessor(CourseCohort cohort, UUID professorId, CohortProfessorRole role) {
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(professorId)
                .role(role)
                .active(true)
                .build());
    }

    private void persistEnrollment(CourseCohort cohort, UUID studentId, EnrollmentStatus status) {
        enrollmentRepository.save(new Enrollment(
                cohort, studentId, Enrollment.TYPE_INVITATION_CODE, status, studentId));
    }

    /**
     * Builds a client whose authenticated identity is the given user and role.
     *
     * @param userId authenticated user identifier
     * @param role role included by the gateway in the request headers
     * @return configured MockMvc client
     */
    private MockMvc clientFor(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private MockMvc serviceClientWithScope(String scopes) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "community-service")
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    private String membershipPath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId + "/membership";
    }

    @Test
    void unassignedGestorCannotResolveMembership() throws Exception {
        CourseCohort cohort = persistCohort();

        mockMvc.perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isForbidden());

        assignProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR);

        mockMvc.perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.role", is("GESTOR")))
                .andExpect(jsonPath("$.can_read", is(true)))
                .andExpect(jsonPath("$.can_write", is(true)));
    }

    @Test
    void resolvesProfessorMembershipFromTheirCohortAssignment() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);

        clientFor(professorId, "PROFESSOR").perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("PROFESSOR")))
                .andExpect(jsonPath("$.can_read", is(true)))
                .andExpect(jsonPath("$.can_write", is(true)));
    }

    @Test
    void resolvesGestorProfessorMembershipFromTheirCohortAssignment() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.GESTOR);

        clientFor(professorId, "PROFESSOR").perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("GESTOR")))
                .andExpect(jsonPath("$.can_read", is(true)))
                .andExpect(jsonPath("$.can_write", is(true)));
    }

    @Test
    void resolvesReadOnlyProfessorMembershipWithoutWriteAccess() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);

        clientFor(professorId, "PROFESSOR").perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("PROFESSOR_READ_ONLY")))
                .andExpect(jsonPath("$.can_write", is(false)));
    }

    @Test
    void resolvesStudentMembershipForAValidatedEnrollment() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        persistEnrollment(cohort, studentId, EnrollmentStatus.VALIDATED);

        clientFor(studentId, "STUDENT").perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("STUDENT")))
                .andExpect(jsonPath("$.can_read", is(true)))
                .andExpect(jsonPath("$.can_write", is(false)));
    }

    @Test
    void rejectsAStudentWithOnlyAPendingEnrollment() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        persistEnrollment(cohort, studentId, EnrollmentStatus.PENDING);

        clientFor(studentId, "STUDENT").perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAUserWithNoRelationToTheCohort() throws Exception {
        CourseCohort cohort = persistCohort();

        clientFor(UUID.randomUUID(), "STUDENT").perform(get(membershipPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsForbiddenForACohortThatDoesNotExist() throws Exception {
        mockMvc.perform(get(membershipPath(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsCreationWhenStartDateIsBeforeToday() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", null));

        mockMvc.perform(post("/api/course/course-cohorts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "course_base_id": "%s",
                                  "start_date": "2020-01-01",
                                  "end_date": "2027-04-01"
                                }
                                """.formatted(courseBase.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));

        assertEquals(0, courseCohortRepository.count());
    }

    @Test
    void activationWithAiWithoutApprovedCalibrationKeepsCohortInDraft() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.PENDING);
        cohort.setAiEnabled(true);
        courseCohortRepository.save(cohort);
        persistRosterEntry(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_COHORT_CALIBRATION_NOT_APPROVED")))
                .andExpect(jsonPath("$.params.calibrationStatus", is("PENDING")))
                .andExpect(jsonPath("$.message", containsString("APPROVED")));

        CourseCohort unchanged = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertEquals(CohortStatus.DRAFT, unchanged.getStatus());
        assertNull(unchanged.getInvitationCode());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void gestorActivatesCohortWithAiAndApprovedCalibration() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.APPROVED);
        cohort.setAiEnabled(true);
        courseCohortRepository.save(cohort);
        persistRosterEntry(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.ai_enabled", is(true)))
                .andExpect(jsonPath("$.calibration_status", is("APPROVED")))
                .andExpect(jsonPath("$.invitation_code", notNullValue()));

        CourseCohort activated = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertEquals(CohortStatus.ACTIVE, activated.getStatus());
        assertNotNull(activated.getInvitationCode());
        verify(eventPublisher).publish(eq(cohort.getId().toString()), argThat(event -> {
            if (!CourseEventTypes.COURSE_COHORT_ACTIVATED.equals(event.eventType())
                    || event.eventVersion()
                    != CourseEventTypes.COURSE_COHORT_ACTIVATED_VERSION
                    || !(event.payload() instanceof CourseCohortActivated payload)) {
                return false;
            }
            return cohort.getId().equals(payload.courseCohortId())
                    && cohort.getCourseBase().getId().equals(payload.courseBaseId())
                    && cohort.getCourseBase().getInstitution().getId()
                    .equals(payload.institutionId());
        }));
    }

    @Test
    void activationWithoutRosterSucceeds() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.APPROVED);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.invitation_code", notNullValue()));

        CourseCohort updated = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertEquals(CohortStatus.ACTIVE, updated.getStatus());
        assertNotNull(updated.getInvitationCode());
    }

    @Test
    void activationWhenCohortIsNotDraftRejectsWithCourseCohortNotDraft() throws Exception {
        CourseCohort cohort = persistCohort();
        persistRosterEntry(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("COURSE_COHORT_NOT_DRAFT")))
                .andExpect(jsonPath("$.params.status", is("ACTIVE")))
                .andExpect(jsonPath("$.message", containsString("Only a DRAFT Course Cohort can be activated")));

        CourseCohort unchanged = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertEquals(CohortStatus.ACTIVE, unchanged.getStatus());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void gestorActivatesCohortWithAiDisabled() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.PENDING);
        persistRosterEntry(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.ai_enabled", is(false)));

        assertFalse(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAiEnabled());
    }

    @Test
    void assignedProfessorDisablesAiOfActiveCohort() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);

        clientFor(professorId, "PROFESSOR")
                .perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.ai_enabled", is(false)));

        assertFalse(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAiEnabled());
    }

    @Test
    void gestorMovesTheCohortToAnotherSubject() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR);
        Institution institution = institutionRepository.findAll().getFirst();
        CourseBase english = courseBaseRepository.save(TestOrganization.courseBase(institution, "Inglés I", null));

        mockMvc.perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"course_base_id\": \"%s\"}".formatted(english.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_base_id", is(english.getId().toString())))
                .andExpect(jsonPath("$.course_base_name", is("Inglés I")))
                .andExpect(jsonPath("$.status", is("ACTIVE")));

        assertEquals(english.getId(), courseCohortRepository.findById(cohort.getId()).orElseThrow()
                .getCourseBase().getId());
    }

    @Test
    void rejectsMovingTheCohortToAnInactiveSubject() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR);
        UUID previousSubject = cohort.getCourseBase().getId();
        Institution institution = institutionRepository.findAll().getFirst();
        CourseBase inactive = TestOrganization.courseBase(institution, "Inactiva", null);
        inactive.deactivate();
        inactive = courseBaseRepository.save(inactive);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"course_base_id\": \"%s\"}".formatted(inactive.getId())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("COURSE_BASE_NOT_FOUND")));

        assertEquals(previousSubject, courseCohortRepository.findById(cohort.getId()).orElseThrow()
                .getCourseBase().getId());
    }

    @Test
    void requestingAiOnActiveCohortWithoutCalibrationRecordsTheRequestAndReturnsAccepted() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR);
        cohort.setAiEnabled(false);
        courseCohortRepository.save(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": true}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ai_enabled", is(false)))
                .andExpect(jsonPath("$.calibration_status", is("PENDING")))
                .andExpect(jsonPath("$.ai_requested_at", notNullValue()))
                .andExpect(jsonPath("$.next_step", is("calibrate")));

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertFalse(saved.isAiEnabled());
        assertNotNull(saved.getAiRequestedAt());
    }

    @Test
    void requestingAiOnADraftCohortRecordsTheRequestAndReturnsAccepted() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.PENDING);
        assignProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR);
        cohort.setAiEnabled(false);
        courseCohortRepository.save(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": true}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ai_enabled", is(false)))
                .andExpect(jsonPath("$.calibration_status", is("PENDING")))
                .andExpect(jsonPath("$.ai_requested_at", notNullValue()))
                .andExpect(jsonPath("$.next_step", is("calibrate")));

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertFalse(saved.isAiEnabled());
        assertNotNull(saved.getAiRequestedAt());
    }

    @Test
    void studentAssignedAsProfessorCanUpdateCohortConfiguration() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        assignProfessor(cohort, studentId, CohortProfessorRole.PROFESSOR);

        clientFor(studentId, "STUDENT")
                .perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isOk());

        assertFalse(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAiEnabled());
    }

    @Test
    void pureStudentWithoutAssignmentCannotUpdateCohortConfiguration() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();

        clientFor(studentId, "STUDENT")
                .perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void enrolledStudentWithoutAssignmentCannotUseTheCohortWriteEndpoints() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        persistEnrollment(cohort, studentId, EnrollmentStatus.VALIDATED);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);
        UUID classmateId = UUID.randomUUID();
        persistEnrollment(cohort, classmateId, EnrollmentStatus.VALIDATED);
        UUID enrollmentId = enrollmentRepository
                .findByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), classmateId).orElseThrow().getId();
        String base = "/api/course/course-cohorts/" + cohort.getId();
        String participant = base + "/participants/" + enrollmentId;
        String groupBody = "{\"cohort_group_id\":\"" + UUID.randomUUID() + "\"}";
        // legacyRoles lets STUDENT through for student TAs; the cohort write check is what stops this student.
        MockMvc student = clientFor(studentId, "STUDENT");

        List<MockHttpServletRequestBuilder> writes = List.of(
                patch(base + "/activate"),
                post(base + "/archive"),
                patch(base + "/deactivate"),
                json(post(base + "/clone"), "{\"name\":\"Copia\",\"start_date\":\""
                        + LocalDate.now().plusDays(10) + "\",\"end_date\":\"" + LocalDate.now().plusDays(90) + "\"}"),
                json(post(base + "/groups"), "{\"name\":\"Grupo A\"}"),
                json(put(base + "/groups/" + UUID.randomUUID()), "{\"name\":\"Grupo B\"}"),
                delete(base + "/groups/" + UUID.randomUUID()),
                json(patch(participant + "/role"), "{\"new_role\":\"PROFESSOR\"}"),
                json(put(participant + "/group"), groupBody),
                json(patch(participant + "/group"), groupBody),
                delete(participant + "/groups/" + UUID.randomUUID()),
                json(put(participant + "/groups"), "{\"cohort_group_ids\":[]}"),
                json(patch(base + "/professors/" + professorId), "{\"active\":false,\"reason\":\"Baja\"}"),
                json(put(base + "/configuration"), "{\"parameters\":{\"x\":1}}").header("If-Match", "\"0\""),
                json(patch(base + "/configuration"), "{\"parameters\":{\"x\":1}}").header("If-Match", "\"0\""),
                delete(base + "/configuration/x").header("If-Match", "\"0\""));

        for (MockHttpServletRequestBuilder write : writes) {
            var response = student.perform(write).andReturn();
            assertEquals(403, response.getResponse().getStatus(), response.getRequest().getMethod() + " "
                    + response.getRequest().getRequestURI() + " " + response.getResponse().getContentAsString());
        }
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void readOnlyProfessorCannotChangeAi() throws Exception {
        CourseCohort cohort = persistCohort();
        cohort.setAiEnabled(true);
        courseCohortRepository.save(cohort);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);

        clientFor(professorId, "PROFESSOR")
                .perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isForbidden());

        assertTrue(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAiEnabled());
    }

    @Test
    void archivedCohortCannotChangeAi() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR);
        cohort.setAiEnabled(true);
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);

        mockMvc.perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isConflict());

        assertTrue(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAiEnabled());
    }

    @Test
    void professorWithoutAssignmentCannotActivateCohort() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.APPROVED);
        persistRosterEntry(cohort);

        buildMockMvcForRole("PROFESSOR")
                .perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isForbidden());

        assertEquals(CohortStatus.DRAFT,
                courseCohortRepository.findById(cohort.getId()).orElseThrow().getStatus());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void assignedProfessorActivatesCohort() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.PENDING);
        persistRosterEntry(cohort);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);

        clientFor(professorId, "PROFESSOR")
                .perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ai_enabled\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")));
    }

    @Test
    void readOnlyProfessorCannotActivateCohort() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.APPROVED);
        persistRosterEntry(cohort);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);

        clientFor(professorId, "PROFESSOR")
                .perform(patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isForbidden());

        assertEquals(CohortStatus.DRAFT,
                courseCohortRepository.findById(cohort.getId()).orElseThrow().getStatus());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void anonymousUserCannotActivateCohort() throws Exception {
        CourseCohort cohort = persistDraftCohort(CalibrationStatus.APPROVED);
        persistRosterEntry(cohort);
        MockMvc anonymousMockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        anonymousMockMvc.perform(
                        patch("/api/course/course-cohorts/{id}/activate", cohort.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code", is("UNAUTHENTICATED")));

        assertEquals(CohortStatus.DRAFT,
                courseCohortRepository.findById(cohort.getId()).orElseThrow().getStatus());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void cloneCourseCohortSuccess() throws Exception {
        CourseCohort origin = persistDraftCohort(CalibrationStatus.APPROVED);
        origin.setSettings(java.util.Map.of("color", "#10b981", "modality", "VIRTUAL"));
        origin.setAiEnabled(false);
        courseCohortRepository.save(origin);

        java.time.LocalDate futureStart = java.time.LocalDate.now().plusMonths(1);
        java.time.LocalDate futureEnd = java.time.LocalDate.now().plusMonths(4);

        String cloneJson = String.format("""
                {
                    "start_date": "%s",
                    "end_date": "%s",
                    "name": "Comisión Clonada",
                    "inherit_settings": true,
                    "inherit_professors": true,
                    "inherit_sections": true,
                    "inherit_materials": false,
                    "inherit_restrictions": true
                }
                """, futureStart, futureEnd);

        mockMvc.perform(post("/api/course/course-cohorts/{id}/clone", origin.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cloneJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cohort.id", notNullValue()))
                .andExpect(jsonPath("$.cohort.status", is("DRAFT")))
                .andExpect(jsonPath("$.cohort.course_cohort_origin_id", is(origin.getId().toString())))
                .andExpect(jsonPath("$.cohort.start_date", is(futureStart.toString())))
                .andExpect(jsonPath("$.cohort.end_date", is(futureEnd.toString())))
                .andExpect(jsonPath("$.cohort.settings.display_name", is("Comisión Clonada")))
                .andExpect(jsonPath("$.cohort.settings.color", is("#10b981")))
                .andExpect(jsonPath("$.cohort.ai_enabled", is(false)))
                .andExpect(jsonPath("$.section_id_map", notNullValue()))
                .andExpect(jsonPath("$.material_id_map", notNullValue()));
    }

    private CourseCohort persistDraftCohort(CalibrationStatus calibrationStatus) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programacion IV", null));
        CourseCohort cohort = new CourseCohort(
                courseBase,
                java.time.LocalDate.of(2026, 4, 1),
                java.time.LocalDate.of(2026, 7, 31));
        cohort.setCalibrationStatus(calibrationStatus);
        return courseCohortRepository.save(cohort);
    }

    private void persistRosterEntry(CourseCohort cohort) {
        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort)
                .studentNumber("12345")
                .institutionalEmail("usuario122@example.com")
                .active(true)
                .build());
    }
}

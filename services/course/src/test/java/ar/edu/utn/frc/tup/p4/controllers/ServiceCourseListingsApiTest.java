package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Service-to-service listings requested by the marketplace (issue #119):
 * {@code GET /enrollments?student_id=} and {@code GET /course-cohorts?professor_id=}.
 * Both are reachable only with a service token carrying
 * {@code course.enrollment.read}, and resolve the target user from the query
 * parameter instead of the authenticated principal.
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
class ServiceCourseListingsApiTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "market-service")
                        .header("X-Service-Scopes", "MS,course.enrollment.read"))
                .build();
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort persistCohort(String baseName) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, baseName, "Descripcion"));
        CourseCohort cohort = new CourseCohort(
                courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        return courseCohortRepository.save(cohort);
    }

    private MockMvc mockMvcWithScopes(String scopes) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "market-service")
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    private MockMvc mockMvcAsUser() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "99999999-9999-9999-9999-999999999999")
                        .header("X-User-Roles", "PROFESSOR"))
                .build();
    }

    @Test
    void listsEveryEnrollmentOfTheStudent() throws Exception {
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = persistCohort("Programacion IV");
        enrollmentRepository.save(new Enrollment(
                cohort, studentId, "ROSTER_MATCH", EnrollmentStatus.VALIDATED, studentId));

        mockMvc.perform(get("/api/course/enrollments")
                        .param("student_id", studentId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].cohort_id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$[0].course_base_name").value("Programacion IV"))
                .andExpect(jsonPath("$[0].cohort_status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].enrollment_status").value("VALIDATED"));
    }

    @Test
    void returnsAnEmptyListForAStudentWithoutEnrollments() throws Exception {
        persistCohort("Programacion IV");

        mockMvc.perform(get("/api/course/enrollments")
                        .param("student_id", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void rejectsTheEnrollmentListingWithoutTheStudentId() throws Exception {
        mockMvc.perform(get("/api/course/enrollments"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listsEveryCohortOfTheProfessorWithHisRole() throws Exception {
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = persistCohort("Programacion IV");
        courseCohortProfessorRepository.save(new CourseCohortProfessor(
                cohort, professorId, CohortProfessorRole.PROFESSOR));

        mockMvc.perform(get("/api/course/course-cohorts")
                        .param("professor_id", professorId.toString())
                        .param("status", "ACTIVE")
                        .param("page", "0")
                        .param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.content[0].course_base_name").value("Programacion IV"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].professor_role").value("PROFESSOR"))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    void returnsAnEmptyPageForAProfessorWithoutCohorts() throws Exception {
        persistCohort("Programacion IV");

        mockMvc.perform(get("/api/course/course-cohorts")
                        .param("professor_id", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    void filtersProfessorCohortsByStatus() throws Exception {
        UUID professorId = UUID.randomUUID();
        CourseCohort cohort = persistCohort("Programacion IV");
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);
        courseCohortProfessorRepository.save(new CourseCohortProfessor(
                cohort, professorId, CohortProfessorRole.PROFESSOR));

        mockMvc.perform(get("/api/course/course-cohorts")
                        .param("professor_id", professorId.toString())
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));
    }

    @Test
    void rejectsTheCohortListingWithoutTheProfessorId() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAServiceWithoutTheScope() throws Exception {
        MockMvc unscoped = mockMvcWithScopes("MS");

        unscoped.perform(get("/api/course/enrollments")
                        .param("student_id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
        unscoped.perform(get("/api/course/course-cohorts")
                        .param("professor_id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAPersonPrincipal() throws Exception {
        MockMvc person = mockMvcAsUser();

        person.perform(get("/api/course/enrollments")
                        .param("student_id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
        person.perform(get("/api/course/course-cohorts")
                        .param("professor_id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void keepsTheEnrollmentCreationOnlyForStudents() throws Exception {
        mockMvc.perform(post("/api/course/enrollments")
                        .contentType("application/json")
                        .content("{\"invitation_code\":\"ABC\",\"student_number\":\"1\"}"))
                .andExpect(status().isForbidden());
    }
}

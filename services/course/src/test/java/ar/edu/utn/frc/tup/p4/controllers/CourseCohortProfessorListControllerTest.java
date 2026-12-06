package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class CourseCohortProfessorListControllerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = buildMockMvcForRole("GESTOR");
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @Test
    void listsOnlyActiveAssignedProfessors() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID activeProfessorId = UUID.randomUUID();
        UUID readOnlyProfessorId = UUID.randomUUID();
        UUID inactiveProfessorId = UUID.randomUUID();
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(
                        cohort, activeProfessorId, CohortProfessorRole.PROFESSOR));
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(
                        cohort, readOnlyProfessorId, CohortProfessorRole.PROFESSOR_READ_ONLY));
        CourseCohortProfessor inactiveAssignment = courseCohortProfessorRepository.save(
                new CourseCohortProfessor(
                        cohort, inactiveProfessorId, CohortProfessorRole.PROFESSOR));
        inactiveAssignment.setActive(false);
        courseCohortProfessorRepository.save(inactiveAssignment);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.total_pages", is(1)))
                .andExpect(jsonPath("$.content[0].id", notNullValue()))
                .andExpect(jsonPath("$.content[0].course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.content[0].professor_id", notNullValue()))
                .andExpect(jsonPath("$.content[0].rol", notNullValue()))
                .andExpect(jsonPath("$.content[0].activo", is(true)))
                .andExpect(jsonPath("$.content[0].created_at", notNullValue()))
                .andExpect(jsonPath("$.content[*].professor_id",
                        containsInAnyOrder(
                                activeProfessorId.toString(),
                                readOnlyProfessorId.toString())));
    }

    @Test
    void honorsPaginationAndSorting() throws Exception {
        CourseCohort cohort = seedCohort();
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR));
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(cohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR));
        courseCohortProfessorRepository.save(
                new CourseCohortProfessor(
                        cohort, UUID.randomUUID(), CohortProfessorRole.PROFESSOR_READ_ONLY));

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(1)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(3)));

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .param("sort", "professorId,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)));
    }

    @Test
    void sortsByCreatedAtPropertyReturnsOkRatherThanServerError() throws Exception {
        CourseCohort cohort = seedCohort();
        for (int i = 0; i < 3; i++) {
            courseCohortProfessorRepository.save(
                    new CourseCohortProfessor(cohort, UUID.randomUUID(),
                            CohortProfessorRole.PROFESSOR));
        }

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .param("sort", "createdAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)));
    }

    @Test
    void returnsEmptyPageWhenNoProfessorsAreAssigned() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.total_elements", is(0)))
                .andExpect(jsonPath("$.total_pages", is(0)));
    }

    @Test
    void rejectsProfessorRoleFromListingProfessors() throws Exception {
        CourseCohort cohort = seedCohort();

        buildMockMvcForRole("PROFESSOR").perform(get(
                        "/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsListingWhenCohortDoesNotExist() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")))
                .andExpect(jsonPath("$.message", containsString("Course Cohort")));
    }

    @Test
    void rejectsListingWithAnInvalidSortField() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .param("sort", "unknownField,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));
    }

    @Test
    void rejectsListingWithAPageSizeBelowTheDeclaredMinimum() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));
    }

    @Test
    void allowsAnAdminToViewCohortProfessors() throws Exception {
        CourseCohort cohort = seedCohort();

        buildMockMvcForRole("ADMIN")
                .perform(get("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId()))
                .andExpect(status().isOk());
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

    private CourseCohort seedCohort() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programación IV", "Descripción"));
        return courseCohortRepository.save(
                new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31)));
    }
}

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
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class CourseCohortProfessorInviteControllerTest {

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

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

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
    void invitesProfessorWithReadWriteRoleToACohort() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.randomUUID();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s",
                                  "rol": "PROFESSOR"
                                }
                                """.formatted(professorId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.professor_id", is(professorId.toString())))
                .andExpect(jsonPath("$.rol", is("PROFESSOR")))
                .andExpect(jsonPath("$.activo", is(true)))
                .andExpect(jsonPath("$.created_at", notNullValue()));

        assertEquals(1, courseCohortProfessorRepository.count());
        CourseCohortProfessor assignment = courseCohortProfessorRepository.findAll().get(0);
        assertEquals(professorId, assignment.getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, assignment.getRole());
        assertEquals(cohort.getId(), assignment.getCourseCohort().getId());
    }

    @Test
    void invitesProfessorWithReadOnlyRoleToACohort() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.randomUUID();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s",
                                  "rol": "PROFESSOR_READ_ONLY"
                                }
                                """.formatted(professorId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.professor_id", is(professorId.toString())))
                .andExpect(jsonPath("$.rol", is("PROFESSOR_READ_ONLY")))
                .andExpect(jsonPath("$.activo", is(true)));

        CourseCohortProfessor assignment = courseCohortProfessorRepository.findAll().get(0);
        assertEquals(CohortProfessorRole.PROFESSOR_READ_ONLY, assignment.getRole());
    }

    @Test
    void invitesStudentAsTeachingStaffToACohort() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID studentId = UUID.randomUUID();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s",
                                  "rol": "PROFESSOR"
                                }
                                """.formatted(studentId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.professor_id", is(studentId.toString())))
                .andExpect(jsonPath("$.rol", is("PROFESSOR")))
                .andExpect(jsonPath("$.activo", is(true)));

        assertEquals(1, courseCohortProfessorRepository.count());
        CourseCohortProfessor assignment = courseCohortProfessorRepository.findAll().get(0);
        assertEquals(studentId, assignment.getProfessorId());
        assertEquals(CohortProfessorRole.PROFESSOR, assignment.getRole());
    }

    @Test
    void rejectsDuplicateInvitationForTheSameProfessor() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.randomUUID();

        String body = """
                {
                  "professor_id": "%s",
                  "rol": "PROFESSOR"
                }
                """.formatted(professorId);

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.code", is("CONFLICT")))
                .andExpect(jsonPath("$.message", containsString("already assigned")));

        assertEquals(1, courseCohortProfessorRepository.count());
    }

    @Test
    void allowsReinvitingWithdrawnProfessor() throws Exception {
        CourseCohort cohort = seedCohort();
        UUID professorId = UUID.randomUUID();

        String body = """
                {
                  "professor_id": "%s",
                  "rol": "PROFESSOR"
                }
                """.formatted(professorId);

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        CourseCohortProfessor assignment = courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorId(cohort.getId(), professorId)
                .orElseThrow();
        assignment.setActive(false);
        courseCohortProfessorRepository.save(assignment);

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activo", is(true)));

        assertEquals(1, courseCohortProfessorRepository.count());
        assertTrue(courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorId(cohort.getId(), professorId)
                .orElseThrow()
                .isActive());
    }

    @Test
    void rejectsProfessorRoleFromInvitingProfessors() throws Exception {
        CourseCohort cohort = seedCohort();

        buildMockMvcForRole("PROFESSOR").perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s",
                                  "rol": "PROFESSOR"
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isForbidden());

        assertEquals(0, courseCohortProfessorRepository.count());
    }

    @Test
    void rejectsInvitationWhenCohortDoesNotExist() throws Exception {
        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s",
                                  "rol": "PROFESSOR"
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")))
                .andExpect(jsonPath("$.message", containsString("Course Cohort")));

        assertEquals(0, courseCohortProfessorRepository.count());
    }

    @Test
    void rejectsInvitationWhenMandatoryFieldsAreMissing() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "rol": "PROFESSOR"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("professorId: es obligatorio"));

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "professor_id": "%s"
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("rol: es obligatorio"));

        assertEquals(0, courseCohortProfessorRepository.count());
    }

    @Test
    void rejectsMalformedRequestBody() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"professor_id\": \"not-a-valid-uuid\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(
                        "Request body is malformed or carries an invalid value"));

        assertEquals(0, courseCohortProfessorRepository.count());
    }

    @Test
    void rejectsAnAdminBecauseItIsNotAManagementRoleAnymore() throws Exception {
        CourseCohort cohort = seedCohort();

        buildMockMvcForRole("ADMIN")
                .perform(post("/api/course/course-cohorts/{courseCohortId}/professors",
                        cohort.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"professor_id\": \"%s\", \"rol\": \"PROFESSOR\"}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isForbidden());

        assertEquals(0, courseCohortProfessorRepository.count());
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
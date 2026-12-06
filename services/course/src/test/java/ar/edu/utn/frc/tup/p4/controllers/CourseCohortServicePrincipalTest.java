package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the read of a Course Cohort by a microservice principal, which the
 * LLM service uses with the {@code course.cohorts.read} scope to learn whether
 * the cohort uses AI, next to the unchanged person access.
 */
@SpringBootTest
@Transactional
class CourseCohortServicePrincipalTest {

    private static final UUID GESTOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    private static final UUID AUTHORING_COHORT_ID =
            UUID.fromString("01890ef0-7f90-4000-8000-000000000001");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseSectionRepository courseSectionRepository;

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

    @PersistenceContext
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        courseSectionRepository.deleteAll();
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private MockMvc serviceClient(String scopes) {
        return serviceClient("llm-service", scopes);
    }

    private MockMvc serviceClient(String serviceId, String scopes) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", serviceId)
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    private MockMvc personClient(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private CourseCohort persistCohort(boolean aiEnabled) {
        return persistCohort(null, aiEnabled, false);
    }

    private CourseCohort persistCohort(UUID id, boolean aiEnabled, boolean authoringEnabled) {
        Institution institution = institutionRepository.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setAiEnabled(aiEnabled);
        cohort.setAuthoringEnabled(authoringEnabled);
        CourseCohort saved = courseCohortRepository.saveAndFlush(cohort);
        if (id == null || id.equals(saved.getId())) {
            courseCohortProfessorRepository.save(new CourseCohortProfessor(
                    saved, GESTOR_ID, CohortProfessorRole.GESTOR));
            return saved;
        }
        entityManager.createNativeQuery("UPDATE course_cohort SET id = :id WHERE id = :currentId")
                .setParameter("id", id)
                .setParameter("currentId", saved.getId())
                .executeUpdate();
        entityManager.clear();
        CourseCohort found = courseCohortRepository.findById(id).orElseThrow();
        courseCohortProfessorRepository.save(new CourseCohortProfessor(
                found, GESTOR_ID, CohortProfessorRole.GESTOR));
        return found;
    }

    private String cohortPath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId;
    }

    @Test
    void serviceWithCohortsScopeReadsTheAiChoice() throws Exception {
        CourseCohort cohort = persistCohort(false);

        serviceClient("MS,course.cohorts.read").perform(get(cohortPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.ai_enabled", is(false)))
                .andExpect(jsonPath("$.authoring_enabled", is(false)))
                .andExpect(jsonPath("$.calibration_status", is("PENDING")));
    }

    @Test
    void practicalChallengesServiceReadsTheAuthoringContract() throws Exception {
        persistCohort(AUTHORING_COHORT_ID, true, true);

        serviceClient("practical-challenge-service", "MS,course.cohorts.read")
                .perform(get(cohortPath(AUTHORING_COHORT_ID)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id", is(AUTHORING_COHORT_ID.toString())))
                .andExpect(jsonPath("$.ai_enabled", is(true)))
                .andExpect(jsonPath("$.authoring_enabled", is(true)))
                .andExpect(jsonPath("$.course_base_id", notNullValue()))
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.calibration_status", is("PENDING")));
    }

    @ParameterizedTest(name = "ai={0} authoring={1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void servesEveryAuthoringTruthTableCombination(boolean aiEnabled, boolean authoringEnabled) throws Exception {
        persistCohort(AUTHORING_COHORT_ID, aiEnabled, authoringEnabled);

        serviceClient("practical-challenge-service", "MS,course.cohorts.read")
                .perform(get(cohortPath(AUTHORING_COHORT_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(AUTHORING_COHORT_ID.toString())))
                .andExpect(jsonPath("$.ai_enabled", is(aiEnabled)))
                .andExpect(jsonPath("$.authoring_enabled", is(authoringEnabled)));

        personClient(GESTOR_ID, "GESTOR")
                .perform(patch(cohortPath(AUTHORING_COHORT_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authoring_enabled\":" + authoringEnabled + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(AUTHORING_COHORT_ID.toString())))
                .andExpect(jsonPath("$.ai_enabled", is(aiEnabled)))
                .andExpect(jsonPath("$.authoring_enabled", is(authoringEnabled)));
    }

    @Test
    void serviceWithEnrollmentScopeKeepsItsAccess() throws Exception {
        CourseCohort cohort = persistCohort(true);

        serviceClient("MS,course.enrollment.read").perform(get(cohortPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ai_enabled", is(true)))
                .andExpect(jsonPath("$.authoring_enabled", is(false)));
    }

    @Test
    void serviceWithoutTheScopeIsForbidden() throws Exception {
        CourseCohort cohort = persistCohort(true);

        serviceClient("practical-challenge-service", "MS")
                .perform(get(cohortPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceWithAWrongScopeIsForbidden() throws Exception {
        CourseCohort cohort = persistCohort(true);

        serviceClient("practical-challenge-service", "MS,course.sections.read")
                .perform(get(cohortPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceReadScopeCannotPatchTheAuthoringPreference() throws Exception {
        CourseCohort cohort = persistCohort(true);

        serviceClient("practical-challenge-service", "MS,course.cohorts.read")
                .perform(patch(cohortPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authoring_enabled\":true}"))
                .andExpect(status().isForbidden());

        assertFalse(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAuthoringEnabled());
    }

    @Test
    void practicalServiceOnAMissingCohortReturns404() throws Exception {
        serviceClient("practical-challenge-service", "MS,course.cohorts.read")
                .perform(get(cohortPath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    void gestorStillReadsTheCohort() throws Exception {
        CourseCohort cohort = persistCohort(true);

        personClient(GESTOR_ID, "GESTOR").perform(get(cohortPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ai_enabled", is(true)))
                .andExpect(jsonPath("$.authoring_enabled", is(false)));
    }

    @Test
    void studentStillReadsTheAuthoringPreference() throws Exception {
        CourseCohort cohort = persistCohort(UUID.randomUUID(), false, true);

        personClient(GESTOR_ID, "STUDENT").perform(get(cohortPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ai_enabled", is(false)))
                .andExpect(jsonPath("$.authoring_enabled", is(true)));
    }
}

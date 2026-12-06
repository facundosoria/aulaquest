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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class CourseCohortConfigurationControllerTest {

    private static final String PATH = "/api/course/course-cohorts/{id}";

    private static final UUID GESTOR_ID = UUID.randomUUID();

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

    @BeforeEach
    void setUp() {
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @Test
    void letsAGestorUpdateTheCohortConfiguration() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                {
                  "end_date": "2026-08-15",
                  "settings": {
                    "display_name": "Comisión 1 - Mañana",
                    "description": "Cursada presencial de los martes",
                    "color": "#3A86FF",
                    "modality": "HYBRID",
                    "max_students": 40
                  }
                }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.display_name", is("Comisión 1 - Mañana")))
                .andExpect(jsonPath("$.settings.description", is("Cursada presencial de los martes")))
                .andExpect(jsonPath("$.settings.color", is("#3A86FF")))
                .andExpect(jsonPath("$.settings.modality", is("HYBRID")))
                .andExpect(jsonPath("$.settings.max_students", is(40)))
                .andExpect(jsonPath("$.end_date", is("2026-08-15")))
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")));

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertEquals("Comisión 1 - Mañana", saved.getSettings().get("displayName"));
        assertEquals(LocalDate.of(2026, 8, 15), saved.getEndDate());
        assertEquals(GESTOR_ID, saved.getLastUpdatedUser());
    }

    @Test
    void updatesClassDaysInCohortConfiguration() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                {
                  "settings": {
                    "class_days": ["MONDAY", "WEDNESDAY"]
                  }
                }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.class_days[0]", is("MONDAY")))
                .andExpect(jsonPath("$.settings.class_days[1]", is("WEDNESDAY")));

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertEquals(List.of("MONDAY", "WEDNESDAY"), saved.getSettings().get("classDays"));
    }

    @Test
    void letsAProfessorWithWriteAccessUpdateTheirCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);

        update(clientFor(professorId, "PROFESSOR"), cohort.getId(), """
                { "settings": { "display_name": "Comisión 2" } }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.display_name", is("Comisión 2")));
    }

    @Test
    void keepsOtherSettingsAndClearsAFieldSentEmpty() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setSettings(Map.of("description", "Texto viejo", "maxStudents", 40));
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "description": "" } }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.description").doesNotExist())
                .andExpect(jsonPath("$.settings.max_students", is(40)));
    }

    @Test
    void rejectsAReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);

        update(clientFor(professorId, "PROFESSOR"), cohort.getId(), """
                { "settings": { "display_name": "Intento" } }
                """)
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAProfessorOfAnotherCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(UUID.randomUUID(), "PROFESSOR"), cohort.getId(), """
                { "settings": { "display_name": "Intento" } }
                """)
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAGestorOfAnotherCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(UUID.randomUUID(), "GESTOR"), cohort.getId(), """
                { "settings": { "display_name": "Intento" } }
                """)
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAStudentByPlatformRole() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(UUID.randomUUID(), "STUDENT"), cohort.getId(), """
                { "settings": { "display_name": "Intento" } }
                """)
                .andExpect(status().isForbidden());
    }

    @Test
    void answersANonexistentCohortWithTheSameForbidden() throws Exception {
        update(clientFor(GESTOR_ID, "GESTOR"), UUID.randomUUID(), """
                { "settings": { "display_name": "Intento" } }
                """)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", is("User lacks sufficient permissions")));
    }

    @Test
    void rejectsEditingAnArchivedCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ARCHIVED);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "display_name": "Intento" } }
                """)
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsAnEndDateBeforeTheStartDate() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "end_date": "2026-03-01" }
                """)
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnInvalidColor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "color": "azul" } }
                """)
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsADisplayNameLongerThanTheLimit() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "display_name": "%s" } }
                """.formatted("x".repeat(101)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void validatesSnakeCaseSettingsKeysAndStoresThemInCamelCase() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "max_students": 351 } }
                """)
                .andExpect(status().isBadRequest());

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "max_students": 30, "enrollment_deadline": "2026-04-15" } }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.max_students", is(30)))
                .andExpect(jsonPath("$.settings.enrollment_deadline", is("2026-04-15")));

        Map<String, Object> stored = courseCohortRepository.findById(cohort.getId()).orElseThrow().getSettings();
        assertEquals(30, stored.get("maxStudents"));
        assertEquals("2026-04-15", stored.get("enrollmentDeadline"));
        assertEquals(false, stored.containsKey("max_students"));
    }

    @Test
    void collapsesLegacyDuplicatedSettingsKeysIntoOneWireKey() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);
        cohort.setSettings(new java.util.HashMap<>(Map.of("displayName", "Viejo", "display_name", "Nuevo")));
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "settings": { "color": "#3A86FF" } }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.display_name", is("Nuevo")))
                .andExpect(jsonPath("$.settings.displayName").doesNotExist());

        Map<String, Object> stored = courseCohortRepository.findById(cohort.getId()).orElseThrow().getSettings();
        assertEquals("Nuevo", stored.get("displayName"));
        assertEquals(false, stored.containsKey("display_name"));
    }

    @Test
    void rejectsAnEmptyRequest() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.DRAFT);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), "{}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void enablesAuthoringWithoutTouchingAi() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAiEnabled(false);
        cohort.setAuthoringEnabled(false);
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "authoring_enabled": true }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authoring_enabled", is(true)))
                .andExpect(jsonPath("$.ai_enabled", is(false)))
                .andExpect(jsonPath("$.next_step").doesNotExist());

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertTrue(saved.isAuthoringEnabled());
        assertFalse(saved.isAiEnabled());
        assertNull(saved.getAiRequestedAt());
    }

    @Test
    void disablesAuthoringAndKeepsTheAiPreference() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAiEnabled(true);
        cohort.setAuthoringEnabled(true);
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "authoring_enabled": false }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authoring_enabled", is(false)))
                .andExpect(jsonPath("$.ai_enabled", is(true)));

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertFalse(saved.isAuthoringEnabled());
        assertTrue(saved.isAiEnabled());
    }

    @Test
    void missingAuthoringKeepsTheStoredPreference() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAuthoringEnabled(true);
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "end_date": "2026-08-15" }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authoring_enabled", is(true)))
                .andExpect(jsonPath("$.end_date", is("2026-08-15")));
    }

    @Test
    void nullAuthoringAloneIsStillAnEmptyRequest() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAuthoringEnabled(true);
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "authoring_enabled": null }
                """)
                .andExpect(status().isBadRequest());

        assertTrue(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAuthoringEnabled());
    }

    @Test
    void nullAuthoringWithAnotherFieldKeepsTheStoredPreference() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAuthoringEnabled(true);
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "authoring_enabled": null, "end_date": "2026-08-15" }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authoring_enabled", is(true)))
                .andExpect(jsonPath("$.end_date", is("2026-08-15")));
    }

    @Test
    void rejectsNonBooleanAuthoringValuesWithTheExistingEnvelope() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAuthoringEnabled(false);
        courseCohortRepository.save(cohort);

        List<String> bodies = List.of(
                "{ \"authoring_enabled\": \"true\" }",
                "{ \"authoring_enabled\": 1 }",
                "{ \"authoring_enabled\": 0 }",
                "{ \"authoring_enabled\": 1.5 }",
                "{ \"authoring_enabled\": {} }",
                "{ \"authoring_enabled\": [] }");

        for (String body : bodies) {
            update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));
        }

        assertFalse(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAuthoringEnabled());
    }

    @Test
    void combinedAuthoringAndPendingAiKeepsTheAcceptedResponseAndNextStep() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        cohort.setAiEnabled(false);
        cohort.setAuthoringEnabled(false);
        courseCohortRepository.save(cohort);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "ai_enabled": true, "authoring_enabled": true }
                """)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ai_enabled", is(false)))
                .andExpect(jsonPath("$.authoring_enabled", is(true)))
                .andExpect(jsonPath("$.calibration_status", is("PENDING")))
                .andExpect(jsonPath("$.next_step", is("calibrate")));

        CourseCohort saved = courseCohortRepository.findById(cohort.getId()).orElseThrow();
        assertTrue(saved.isAuthoringEnabled());
        assertFalse(saved.isAiEnabled());
        assertNotNull(saved.getAiRequestedAt());
    }

    @Test
    void assignedProfessorWithWriteAccessEnablesAuthoring() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR);

        update(clientFor(professorId, "PROFESSOR"), cohort.getId(), """
                { "authoring_enabled": true }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authoring_enabled", is(true)));

        assertTrue(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAuthoringEnabled());
    }

    @Test
    void rejectsAuthoringFromAReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR_READ_ONLY);

        update(clientFor(professorId, "PROFESSOR"), cohort.getId(), """
                { "authoring_enabled": true }
                """)
                .andExpect(status().isForbidden());

        assertFalse(courseCohortRepository.findById(cohort.getId()).orElseThrow().isAuthoringEnabled());
    }

    @Test
    void rejectsAuthoringFromAStudent() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(UUID.randomUUID(), "STUDENT"), cohort.getId(), """
                { "authoring_enabled": true }
                """)
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAuthoringOnAnArchivedCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ARCHIVED);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "authoring_enabled": true }
                """)
                .andExpect(status().isConflict());
    }

    @Test
    void ignoresALegacyCasinoFlagFromOldFrontends() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "casino_enabled": true, "settings": { "display_name": "Comision 2" } }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.casino_enabled").doesNotExist());
    }

    @Test
    void rejectsABodyWithOnlyTheLegacyCasinoFlag() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE);

        update(clientFor(GESTOR_ID, "GESTOR"), cohort.getId(), """
                { "casino_enabled": true }
                """)
                .andExpect(status().isBadRequest());
    }

    private ResultActions update(MockMvc client, UUID cohortId, String body) throws Exception {
        return client.perform(patch(PATH, cohortId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private MockMvc clientFor(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(patch("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private CourseCohort persistCohort(CohortStatus status) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programacion IV", "Descripcion"));
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(status);
        cohort = courseCohortRepository.save(cohort);
        assignProfessor(cohort, GESTOR_ID, CohortProfessorRole.GESTOR);
        return cohort;
    }

    private void assignProfessor(CourseCohort cohort, UUID professorId, CohortProfessorRole role) {
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(professorId)
                .role(role)
                .active(true)
                .build());
    }
}

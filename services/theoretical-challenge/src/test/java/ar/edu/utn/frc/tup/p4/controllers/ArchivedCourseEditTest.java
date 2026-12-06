package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.events.CourseCohortArchivedHandler;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU51 #4841, #4844 - CA3 y escenario 3 (CI-54): una pregunta de un curso archivado no se edita (409 con
 * clave i18n y sin version), y el curso del contenido sale de una cohorte validada contra Cursos.
 */
@SpringBootTest
class ArchivedCourseEditTest {

    private static final String QUESTION = """
            {"type": "MULTIPLE_CHOICE", "statement": "%s",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": %d}%s}
            """;

    private static final String STATEMENT = "Que lenguaje compila a bytecode?";

    private static final String ARCHIVED = "course_cohort_id: item.edit.course_archived";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private CourseCohortArchivedHandler archivedHandler;

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    @MockitoBean
    private G02Port courses;

    private MockMvc mvc;

    private ItemEditFixture fixture;

    private final List<UUID> cohorts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        // HU111: las preguntas se crean en un curso; Cursos (simulado abajo) da al profesor como docente.
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        fixture = new ItemEditFixture(mvc, jdbc, mapper, UUID.randomUUID().toString());
        when(courses.membershipOf(any(), any(), any())).thenAnswer(call -> Optional.of(
                new CohortMembership(call.getArgument(0), CohortRole.PROFESSOR, true, true)));
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        cohorts.forEach(cohort -> jdbc.update("DELETE FROM teoricos.course_cohort_state WHERE course_cohort_id = ?",
                cohort));
    }

    @Test
    @DisplayName("HU51 CA3 y escenario 3 (CI-54): con el curso archivado, editar la pregunta da 409 con clave i18n y "
            + "no crea version, aunque sea una errata")
    void ca3EditingAQuestionOfAnArchivedCourseIsRejected() throws Exception {
        final UUID cohort = cohort();
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1, "")), cohort);
        archive(cohort);
        final int versions = fixture.versionsOf(copy);

        fixture.edit(copy, QUESTION.formatted("Que lenguaje compila a bytecode Java?", 1, ""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ITEM_COURSE_ARCHIVED"))
                .andExpect(jsonPath("$.message").value(ARCHIVED));
        fixture.edit(copy, QUESTION.formatted(STATEMENT, 0, ", \"recalculation_confirmed\": true"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(ARCHIVED));

        assertThat(fixture.versionsOf(copy)).as("no se crea version").isEqualTo(versions);
    }

    @Test
    @DisplayName("HU51 CA3: el impacto de una pregunta de un curso archivado tambien da 409, antes del modal")
    void ca3TheImpactOfAnArchivedCourseQuestionIsRejected() throws Exception {
        final UUID cohort = cohort();
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1, "")), cohort);
        archive(cohort);

        fixture.impact(copy, QUESTION.formatted(STATEMENT, 0, ""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(ARCHIVED));
    }

    @Test
    @DisplayName("HU51 CA3: con el curso activo la edicion pasa; el archivado de otra cohorte no la frena")
    void ca3AnActiveCourseIsEditable() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1, "")), cohort());
        archive(cohort());

        fixture.edit(copy, QUESTION.formatted("Que lenguaje compila a bytecode Java?", 1, ""))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("HU51: componer en una cohorte de la que el profesor no es docente con escritura da 403 y no crea "
            + "contenido")
    void composingInACohortTheTeacherDoesNotTeachIsForbidden() throws Exception {
        final UUID cohort = cohort();
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(cohort), any())).thenReturn(Optional.of(
                new CohortMembership(cohort, CohortRole.PROFESSOR_READ_ONLY, true, false)));
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1, ""));
        final UUID challenge = UUID.randomUUID();
        fixture.useChallenge(challenge);

        compose(challenge, item, cohort)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("THEORY_CONTENT_COURSE_COHORT_NOT_MEMBER"))
                .andExpect(jsonPath("$.message").value("course_cohort_id: content.course_cohort.not_member"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?",
                Integer.class, challenge)).isZero();
    }

    @Test
    @DisplayName("HU51: si Cursos no responde, componer con cohorte da 503 y no supone la pertenencia")
    void composingWhileCoursesIsDownIsUnavailable() throws Exception {
        final UUID cohort = cohort();
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(cohort), any())).thenThrow(
                new CoursesUnavailableException(Duration.ofSeconds(5), null));
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1, ""));
        final UUID challenge = UUID.randomUUID();
        fixture.useChallenge(challenge);

        compose(challenge, item, cohort).andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("HU51: recomponer el mismo desafio con otra cohorte da 409; sin cohorte conserva la que tenia")
    void recomposingKeepsTheCohortOfTheChallenge() throws Exception {
        final UUID cohort = cohort();
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1, ""));
        final UUID challenge = UUID.randomUUID();
        fixture.useChallenge(challenge);
        compose(challenge, item, cohort).andExpect(status().isCreated());

        compose(challenge, item, cohort())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("course_cohort_id: content.course_cohort.mismatch"));
        compose(challenge, item, null).andExpect(status().isCreated());

        assertThat(jdbc.queryForList("SELECT course_cohort_id FROM teoricos.contents WHERE challenge_id = ?",
                UUID.class, challenge)).hasSize(2).containsOnly(cohort);
    }

    private ResultActions compose(final UUID challenge, final long item,
                                  final UUID cohort) throws Exception {
        return mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/contents"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"challenge_id": "%s", "course_cohort_id": %s,
                         "items": [{"item_version_id": %d, "order": 1, "points": 100.00}]}
                        """.formatted(challenge, cohort == null ? "null" : "\"" + cohort + "\"",
                        fixture.latestVersionOf(item))));
    }

    private UUID cohort() {
        final UUID cohort = UUID.randomUUID();
        cohorts.add(cohort);
        return cohort;
    }

    private void archive(final UUID cohort) {
        assertThat(archivedHandler.handle("""
                {"event_id": "%s", "event_type": "COURSE_COHORT_ARCHIVED", "event_version": 1,
                 "timestamp": "2026-12-16T00:00:00Z", "producer": "tema-02-cursos-matricula",
                 "organization_id": "%s",
                 "payload": {"course_cohort_id": "%s", "course_base_id": "%s", "archived_at": "2026-12-16T00:00:00Z"}}
                """.formatted(UUID.randomUUID(), TestOrganizations.PRIMARY, cohort, UUID.randomUUID()))).isTrue();
    }
}

package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.services.TotalGradeAdjustmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU51 #4839, #4842 - CA1, escenarios 1 y 2 (CI-66, CI-72): {@code POST /items/{id}/impact} dice la
 * clasificacion, cuantas entregas recalcularia la edicion, cuantas respuestas vuelven a la cola y que
 * contenidos toca, sin guardar nada.
 */
@SpringBootTest
@RecordApplicationEvents
@TestPropertySource(properties = "authz.mode=on")
class ItemImpactIntegrationTest {

    private static final String QUESTION = """
            {"type": "MULTIPLE_CHOICE", "statement": "%s",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": %d}}
            """;

    private static final String STATEMENT = "Que lenguaje compila a bytecode?";

    /** La misma pregunta con el recalculo ya confirmado, como la manda el compositor despues del aviso. */
    private static final String CONFIRMED_QUESTION = """
            {"type": "MULTIPLE_CHOICE", "statement": "%s",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": %d},
             "recalculation_confirmed": true}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private ContentRepository contents;

    @Autowired
    private ItemVersionRepository versions;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private TestPermissions users;

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    @Autowired
    private TotalGradeAdjustmentService totalAdjustments;

    @MockitoBean
    private G02Port courses;

    private MockMvc mvc;

    private ItemEditFixture fixture;

    @BeforeEach
    void setUp() {
        users.reset();
        // HU111: las preguntas se crean en un curso; Cursos (simulado abajo) da al profesor como docente.
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        fixture = new ItemEditFixture(mvc, jdbc, mapper, UUID.randomUUID().toString());
        users.account(UUID.fromString(fixture.teacher()), TestOrganizations.PRIMARY, "PROFESSOR");
        when(courses.membershipOf(any(), any(), any())).thenAnswer(call -> Optional.of(
                new CohortMembership(call.getArgument(1), CohortRole.PROFESSOR, true, true)));
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
    }

    @Test
    @DisplayName("HU51 CA1 (CI-66): el impacto de un cambio de clave da la clasificacion, las entregas, la cola y el "
            + "contenido, y no crea version, auditoria, outbox ni pedido de recalculo")
    void ca1ImpactReportsTheChangeAndWritesNothing() throws Exception {
        final UUID cohort = UUID.randomUUID();
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)), cohort);
        final long version = fixture.latestVersionOf(copy);
        fixture.submit(studentId(), version, "{\"selected_index\": 0}");
        fixture.submit(studentId(), version, "{\"selected_index\": 1}");
        final int versionsBefore = fixture.versionsOf(copy);
        final int auditBefore = fixture.auditRowsOf(copy);
        final int outboxBefore = outboxRows();
        events.clear();

        fixture.impact(copy, QUESTION.formatted(STATEMENT, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"))
                .andExpect(jsonPath("$.estimated_submissions").value(2))
                .andExpect(jsonPath("$.requeued_answers").value(0))
                .andExpect(jsonPath("$.affected_contents.length()").value(1))
                .andExpect(jsonPath("$.affected_contents[0].course_cohort_id").value(cohort.toString()))
                .andExpect(jsonPath("$.affected_contents[0].submissions").value(2))
                .andExpect(jsonPath("$.recalculates").value(true));

        assertThat(fixture.versionsOf(copy)).as("el impacto no crea version").isEqualTo(versionsBefore);
        assertThat(fixture.auditRowsOf(copy)).as("ni auditoria").isEqualTo(auditBefore);
        assertThat(outboxRows()).as("ni eventos al bus").isEqualTo(outboxBefore);
        assertThat(events.stream(RecalculationRequired.class)).as("ni pedido de recalculo").isEmpty();
    }

    @Test
    @DisplayName("D23: la vista previa sube, baja y conserva notas; clasifica cruces con umbral y no escribe filas")
    void gradePreviewReportsBothDirectionsAndWritesNothing() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        final long version = fixture.latestVersionOf(copy);
        final UUID increased = fixture.submit(studentId(), version,
                "{\"selected_index\": 0}");
        final UUID decreased = fixture.submit(studentId(), version,
                "{\"selected_index\": 1}");
        final UUID unchanged = fixture.submit(studentId(), version,
                "{\"selected_index\": 2}");
        final int before = previewRows();

        final JsonNode response = mapper.readTree(mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                        + QUESTION.formatted(STATEMENT, 0) + "}]" + ",\"pass_threshold\":60.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.increased").value(1))
                .andExpect(jsonPath("$.decreased").value(1))
                .andExpect(jsonPath("$.unchanged").value(1))
                .andExpect(jsonPath("$.passed_to_failed").value(1))
                .andExpect(jsonPath("$.failed_to_passed").value(1))
                .andReturn().getResponse().getContentAsString());
        assertThat(response.path("students")).hasSize(3);
        assertThat(response.toString()).contains(increased.toString(), decreased.toString(), unchanged.toString());
        assertThat(gradeFor(response, increased).path("previous_grade").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(gradeFor(response, increased).path("new_grade").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(gradeFor(response, decreased).path("previous_grade").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(gradeFor(response, decreased).path("new_grade").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(previewRows()).isEqualTo(before);
        assertThat(fixture.gradeOf(increased)).isEqualByComparingTo("0.00");
        assertThat(fixture.gradeOf(decreased)).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("D23 (guardado conjunto): dos ediciones del mismo guardado dejan una sola fila por entrega, con la "
            + "nota final y los contadores sin inflar")
    void jointPreviewCountsADeliveryOnceWithTheNoteOfBothEdits() throws Exception {
        final long first = fixture.create(QUESTION.formatted(STATEMENT, 1));
        final long second = fixture.create(QUESTION.formatted(STATEMENT, 1));
        final long[] copies = fixture.composeWithTwo(first, second);
        final long firstVersion = fixture.latestVersionOf(copies[0]);
        final long secondVersion = fixture.latestVersionOf(copies[1]);
        // El alumno acerto las dos con la clave vieja (indice 1): 100 de nota.
        final UUID attempt = fixture.submitAnswers(studentId(), """
                {"item_version_id": %d, "response": {"selected_index": 1}},
                {"item_version_id": %d, "response": {"selected_index": 1}}""".formatted(firstVersion, secondVersion));

        final String body = """
                {"question_edits": [
                  {"item_id": %d, "question": %s},
                  {"item_id": %d, "question": %s}]}
                """.formatted(copies[0], QUESTION.formatted(STATEMENT, 0), copies[1], QUESTION.formatted(STATEMENT, 0));
        final JsonNode response = mapper.readTree(mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE
                        + "/items/impact-preview")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decreased").value(1))
                .andExpect(jsonPath("$.increased").value(0))
                .andReturn().getResponse().getContentAsString());

        assertThat(response.path("students")).as("una fila por entrega, no una por edicion").hasSize(1);
        assertThat(gradeFor(response, attempt).path("previous_grade").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(gradeFor(response, attempt).path("new_grade").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(fixture.gradeOf(attempt)).as("no escribe nada").isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("N-08: editar en el banco una pregunta que solo tienen copias en los desafios no recalcula: sin "
            + "contenidos afectados y recalculates en false")
    void aBankQuestionUsedOnlyByCopiesDoesNotAskForARecalculation() throws Exception {
        final long bank = fixture.create(QUESTION.formatted(STATEMENT, 1));
        fixture.composeWith(bank);

        fixture.impact(bank, QUESTION.formatted(STATEMENT, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"))
                .andExpect(jsonPath("$.estimated_submissions").value(0))
                .andExpect(jsonPath("$.affected_contents.length()").value(0))
                .andExpect(jsonPath("$.recalculates").value(false));
    }

    @Test
    @DisplayName("D23 (D-B): la vista previa de una segunda correccion de la clave cuenta la entrega de la primera "
            + "version, como la recalcula el PUT")
    void previewOfASecondKeyChangeCountsTheSubmissionOfTheFirstVersion() throws Exception {
        final long answeredCopy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        // Acerto con la clave original (indice 1): 100 de nota.
        final UUID attempt = fixture.submit(studentId(), fixture.latestVersionOf(answeredCopy),
                "{\"selected_index\": 1}");
        final long currentCopy = firstKeyChange(attempt, answeredCopy);

        // Segunda correccion, sobre la copia vigente: la clave pasa al indice 0, que el alumno no eligio. La
        // nota asentada sigue en 100 porque el recalculo de la primera lo hace el worker; lo que importa es que
        // la entrega, que contesto la copia de la primera version, entre en la simulacion.
        final JsonNode response = mapper.readTree(mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE
                        + "/items/impact-preview")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[{\"item_id\":" + currentCopy + ",\"question\":"
                                + QUESTION.formatted(STATEMENT, 0) + "}]}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(gradeFor(response, attempt).path("new_grade").decimalValue())
                .as("la entrega de la primera version se simula con la clave nueva").isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("D23 (D-B): el impacto por pregunta de una segunda correccion cuenta la entrega de la primera "
            + "version y su contenido, como la vista previa conjunta")
    void impactOfASecondKeyChangeCountsTheSubmissionOfTheFirstVersion() throws Exception {
        final long answeredCopy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        final UUID attempt = fixture.submit(studentId(), fixture.latestVersionOf(answeredCopy),
                "{\"selected_index\": 1}");
        final long currentCopy = firstKeyChange(attempt, answeredCopy);
        final UUID original = contentOf(attempt);

        fixture.impact(currentCopy, QUESTION.formatted(STATEMENT, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"))
                .andExpect(jsonPath("$.estimated_submissions").value(1))
                .andExpect(jsonPath("$.affected_contents[?(@.content_id == '" + original + "')].submissions")
                        .value(org.hamcrest.Matchers.contains(1)));
    }

    /**
     * La primera correccion de la clave por el cuestionario: pasa al indice 2 y crea otro contenido con otra copia.
     *
     * @param attempt      la entrega de la primera version
     * @param answeredCopy la copia que contesto
     * @return la copia del contenido nuevo, la que nombra la segunda correccion
     */
    private long firstKeyChange(final UUID attempt, final long answeredCopy) throws Exception {
        final UUID original = contentOf(attempt);
        final UUID challenge = jdbc.queryForObject("SELECT challenge_id FROM teoricos.contents WHERE id = ?",
                UUID.class, original);
        mvc.perform(fixture.asTeacher(put(ItemEditFixture.BASE + "/contents/" + original))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"content": {"challenge_id": "%s",
                                  "items": [{"item_version_id": %d, "order": 1, "points": 100.00}]},
                                 "question_edits": [{"item_id": %d, "question": %s}]}
                                """.formatted(challenge, fixture.latestVersionOf(answeredCopy), answeredCopy,
                                CONFIRMED_QUESTION.formatted(STATEMENT, 2))))
                .andExpect(status().isOk());
        final long currentCopy = jdbc.queryForObject("""
                SELECT v.item_id FROM teoricos.content_items ci
                JOIN teoricos.contents c ON c.id = ci.content_id
                JOIN teoricos.item_versions v ON v.id = ci.item_version_id
                WHERE c.challenge_id = ? AND c.deleted_at IS NULL AND ci.deleted_at IS NULL
                ORDER BY c.created_at DESC LIMIT 1""", Long.class, challenge);
        assertThat(currentCopy).isNotEqualTo(answeredCopy);
        return currentCopy;
    }

    private UUID contentOf(final UUID attempt) {
        return jdbc.queryForObject("SELECT content_id FROM teoricos.evaluation WHERE delivery_id = ?",
                UUID.class, attempt);
    }

    @Test
    @DisplayName("D23 / HU18-CA3: la vista previa conjunta es solo del profesor dueno y pide al menos una edicion")
    void jointPreviewIsOwnerOnlyAndNeedsEdits() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        final String body = "{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                + QUESTION.formatted(STATEMENT, 0) + "}]}";
        final ItemEditFixture other = otherTeacherFixture();

        mvc.perform(other.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        final String student = studentId();
        mvc.perform(post(ItemEditFixture.BASE + "/items/impact-preview")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, student)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question_edits\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("D23 + O-6: una entrega con la nota total fijada a mano sale como MANUAL_TOTAL y no cuenta en sube ni baja")
    void gradePreviewFlagsADeliveryWithAManualTotal() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        final long version = fixture.latestVersionOf(copy);
        final UUID manual = fixture.submit(studentId(), version, "{\"selected_index\": 1}");
        final UUID plain = fixture.submit(studentId(), version, "{\"selected_index\": 1}");
        totalAdjustments.adjustForAttempt(TestOrganizations.PRIMARY, fixture.teacher(), manual,
                new BigDecimal("90"), "ajuste del profesor");

        final JsonNode response = mapper.readTree(mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                        + QUESTION.formatted(STATEMENT, 0) + "}]" + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decreased").value(1))
                .andExpect(jsonPath("$.increased").value(0))
                .andExpect(jsonPath("$.manual_total_count").value(1))
                .andReturn().getResponse().getContentAsString());

        assertThat(gradeFor(response, manual).path("status").asText()).isEqualTo("MANUAL_TOTAL");
        assertThat(gradeFor(response, manual).path("previous_grade").decimalValue()).isEqualByComparingTo("90.00");
        assertThat(gradeFor(response, manual).path("new_grade").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(gradeFor(response, plain).path("status").asText()).isEqualTo("READY");
    }

    @Test
    @DisplayName("D23: sin umbral del Motor los dos contadores de aprobado son null")
    void gradePreviewWithoutThresholdDoesNotInventPassingRule() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                        + QUESTION.formatted(STATEMENT, 0) + "}]" + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passed_to_failed").value(nullValue()))
                .andExpect(jsonPath("$.failed_to_passed").value(nullValue()));
    }

    @Test
    @DisplayName("D23 / HU18-CA3: solo el profesor dueno accede a la vista previa")
    void gradePreviewRequiresTheOwner() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        final ItemEditFixture other = otherTeacherFixture();
        mvc.perform(other.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                        + QUESTION.formatted(STATEMENT, 0) + "}]" + "}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("D23 / HU18-CA3: un alumno no puede simular notas de una pregunta")
    void aStudentCannotPreviewGrades() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        mvc.perform(post(ItemEditFixture.BASE + "/items/impact-preview")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, "student-preview")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                        + QUESTION.formatted(STATEMENT, 0) + "}]" + "}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("D23: el umbral del Motor fuera de 0..100 o con mas de dos decimales se rechaza")
    void invalidPassingThresholdIsRejected() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        for (final String threshold : new String[] {"-0.01", "100.01", "60.001"}) {
            mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items/impact-preview"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":"
                        + QUESTION.formatted(STATEMENT, 0) + "}]"
                                    + ",\"pass_threshold\":" + threshold + "}"))
                    .andExpect(status().isBadRequest());
        }
    }

    private int previewRows() {
        return jdbc.queryForObject("SELECT (SELECT count(*) FROM teoricos.item_versions) "
                + "+ (SELECT count(*) FROM teoricos.item_audit) "
                + "+ (SELECT count(*) FROM teoricos.recalculation) "
                + "+ (SELECT count(*) FROM teoricos.evaluation_revision) "
                + "+ (SELECT count(*) FROM teoricos.grade_rectification) "
                + "+ (SELECT count(*) FROM teoricos.outbox_event)", Integer.class);
    }

    private static JsonNode gradeFor(final JsonNode preview, final UUID delivery) {
        for (final JsonNode row : preview.path("students")) {
            if (delivery.toString().equals(row.path("delivery_id").asText())) {
                return row;
            }
        }
        throw new AssertionError("No se encontro la entrega " + delivery);
    }

    @Test
    @DisplayName("HU51 escenario 1 (CI-66): una pregunta respondida por veinte alumnos; cambiar la clave avisa que "
            + "recalcula 20 entregas")
    void scenario1TwentyStudentsAnsweredSoTheKeyChangeRecalculatesTwenty() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        final long version = fixture.latestVersionOf(copy);
        for (int student = 0; student < 20; student++) {
            fixture.submit(studentId(), version,
                    "{\"selected_index\": " + student % 3 + "}");
        }

        fixture.impact(copy, QUESTION.formatted(STATEMENT, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"))
                .andExpect(jsonPath("$.estimated_submissions").value(20))
                .andExpect(jsonPath("$.affected_contents[0].course_cohort_id").doesNotExist());
    }

    @Test
    @DisplayName("HU51 escenario 2 (CI-72): una pregunta que usan dos contenidos de cursos distintos lista los dos "
            + "contenidos con su curso y su cantidad de entregas, de mas a menos")
    void scenario2TwoContentsOfDifferentCoursesAreListedWithTheirCounts() throws Exception {
        final UUID firstCohort = UUID.randomUUID();
        final UUID secondCohort = UUID.randomUUID();
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)), firstCohort);
        final long version = fixture.latestVersionOf(copy);
        fixture.submit(studentId(), version, "{\"selected_index\": 0}");
        // Un contenido anterior a HU50 que apunta a la misma version, en otro curso.
        final UUID second = composeByHand(version, secondCohort);
        for (int student = 0; student < 3; student++) {
            fixture.submit(studentId(), version,
                    "{\"selected_index\": 0}");
        }

        final JsonNode impact = mapper.readTree(fixture.impact(copy, QUESTION.formatted(STATEMENT, 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimated_submissions").value(4))
                .andReturn().getResponse().getContentAsString());

        final JsonNode affected = impact.path("affected_contents");
        assertThat(affected).hasSize(2);
        assertThat(affected.get(0).path("content_id").asText()).isEqualTo(second.toString());
        assertThat(affected.get(0).path("course_cohort_id").asText()).isEqualTo(secondCohort.toString());
        assertThat(affected.get(0).path("submissions").asInt()).isEqualTo(3);
        assertThat(affected.get(1).path("course_cohort_id").asText()).isEqualTo(firstCohort.toString());
        assertThat(affected.get(1).path("submissions").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU51 seguridad: la lista de contenidos trae curso y cantidad, nunca alumnos ni entregas")
    void affectedContentsCarryNoStudentData() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        fixture.submit(studentId(), fixture.latestVersionOf(copy),
                "{\"selected_index\": 0}");

        final JsonNode impact = mapper.readTree(fixture.impact(copy, QUESTION.formatted(STATEMENT, 0))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(impact.path("affected_contents").get(0).propertyNames())
                .containsExactlyInAnyOrder("content_id", "course_cohort_id", "submissions");
        assertThat(impact.toString()).doesNotContain("student-hu51-private");
    }

    @Test
    @DisplayName("HU51 CA1: una errata no recalcula: cero entregas y ningun contenido")
    void anErratumHasNoImpact() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1)));
        fixture.submit(studentId(), fixture.latestVersionOf(copy),
                "{\"selected_index\": 1}");

        fixture.impact(copy, QUESTION.formatted("Que lenguaje compila a bytecode? (corregido)", 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("ERRATUM"))
                .andExpect(jsonPath("$.estimated_submissions").value(0))
                .andExpect(jsonPath("$.affected_contents.length()").value(0));
    }

    @Test
    @DisplayName("HU51 seguridad: el impacto de una pregunta de otro profesor da 404, igual que una inexistente")
    void anotherTeachersQuestionIsNotFound() throws Exception {
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1));
        final ItemEditFixture other = otherTeacherFixture();

        other.impact(item, QUESTION.formatted(STATEMENT, 0)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU51 seguridad: un alumno no puede pedir el impacto (403)")
    void aStudentCannotAskForTheImpact() throws Exception {
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1));
        final String student = studentId();

        mvc.perform(post(ItemEditFixture.BASE + "/items/" + item + "/impact")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, student)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content(QUESTION.formatted(STATEMENT, 0)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU51 CA1: el impacto valida la edicion propuesta como el PUT (400 por campo)")
    void theProposedEditIsValidated() throws Exception {
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1));

        fixture.impact(item, "{\"type\": \"MULTIPLE_CHOICE\", \"payload\": {\"options\": [\"a\", \"b\"]}, "
                        + "\"criterion\": {\"correct_index\": 0}}")
                .andExpect(status().isBadRequest());
    }

    /**
     * Arma a mano un contenido que usa una version ya existente, como los compuestos antes de HU50.
     *
     * @param versionId la version que usa
     * @param cohort    su cohorte
     * @return el contenido
     */
    private UUID composeByHand(final long versionId, final UUID cohort) {
        final UUID challenge = UUID.randomUUID();
        fixture.useChallenge(challenge);
        return transactions.execute(status -> {
            final ItemVersionEntity version = versions.findById(versionId).orElseThrow();
            final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), fixture.teacher(), Instant.now());
            content.setChallengeId(challenge);
            content.setTotalPoints(new BigDecimal("100.00"));
            content.setCorrection(CorrectionMode.IMMEDIATE);
            content.setCourseCohortId(cohort);
            content.addItem(version, 1, new BigDecimal("100.00"));
            return contents.save(content).getId();
        });
    }

    private int outboxRows() {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.outbox_event", Integer.class);
    }

    private String studentId() {
        final UUID student = UUID.randomUUID();
        users.account(student, TestOrganizations.PRIMARY, "STUDENT");
        return student.toString();
    }

    private ItemEditFixture otherTeacherFixture() {
        final String teacher = UUID.randomUUID().toString();
        users.account(UUID.fromString(teacher), TestOrganizations.PRIMARY, "PROFESSOR");
        // El banco es del curso: "otro profesor" es uno que no es docente del curso de la pregunta.
        when(courses.membershipOf(any(), any(), eq(UUID.fromString(teacher)))).thenReturn(Optional.empty());
        return new ItemEditFixture(mvc, jdbc, mapper, teacher);
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}

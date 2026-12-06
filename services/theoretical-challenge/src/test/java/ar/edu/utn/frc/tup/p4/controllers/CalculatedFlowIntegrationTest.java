package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU38 de punta a punta sobre H2, el recorrido del review del PR: alta de la calculada,
 * composicion con una verdadero/falso 50/50, apertura del intento por el motor, vista
 * del alumno, borrador y entrega con nota.
 */
@SpringBootTest
class CalculatedFlowIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "e48d0d3e-1fcf-549b-9c3e-4b09ce91db7a";

    private static final String AREA = """
            {"type": "%s", "statement": "Calcule el area de un rectangulo de base {b} y altura {h}",
             "payload": {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                                       {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]},
             "criterion": %s}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private EvaluationService evaluations;

    private MockMvc mvc;
    private String teacher;
    private UUID challengeId;
    private UUID attemptId;
    private final List<Long> createdItems = new ArrayList<>();
    /** HU50: la version del banco elegida al componer, y la de su copia en el contenido. */
    private final Map<Long, Long> copies = new HashMap<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.calculated_item_draw WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)",
                attemptId.toString(), challengeId.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challengeId);
        for (final Long itemId : createdItems) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU38-CA1..CA3: se da de alta, el motor abre el intento, el alumno ve sus valores y la entrega da 100")
    void aCalculatedQuestionGoesFromTheBankToTheGrade() throws Exception {
        final long calculated = createItem(AREA.formatted("CALCULATED", "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        final long trueFalse = trueFalseItem();
        compose(calculated, trueFalse);

        openAttempt();
        assertThat(drawsOfAttempt()).as("HU38: el motor abre el intento y la calculada queda sorteada").isEqualTo(1);

        final JsonNode view = studentView();
        final JsonNode question = questionOf(view, calculated);
        final int b = question.at("/payload/values/b").asInt();
        final int h = question.at("/payload/values/h").asInt();
        assertThat(b).isBetween(1, 10);
        assertThat(h).isBetween(1, 10);
        assertThat(question.path("statement").asText())
                .isEqualTo("Calcule el area de un rectangulo de base " + b + " y altura " + h);
        assertThat(view.toString()).as("HU15: la formula es la clave y no viaja al alumno")
                .doesNotContain("b * h").doesNotContain("formula").doesNotContain("\"min\"");

        // Las preguntas, no la vista entera: server_time (HU102) cambia en cada lectura.
        assertThat(studentView().path("questions")).as("HU38-CA3: releer la vista no vuelve a sortear")
                .isEqualTo(view.path("questions"));

        saveDraft(calculated, "{\"value\": " + (b * h) + "}", trueFalse);
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
        assertThat(events()).contains("CHALLENGE_CORRECTED");
    }

    @Test
    @DisplayName("HU38-CA3: una respuesta con otros valores que los del sorteo no suma")
    void anAnswerForOtherValuesDoesNotScore() throws Exception {
        final long calculated = createItem(AREA.formatted("CALCULATED", "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        final long trueFalse = trueFalseItem();
        compose(calculated, trueFalse);
        openAttempt();
        final JsonNode question = questionOf(studentView(), calculated);
        final int wrong = question.at("/payload/values/b").asInt() * question.at("/payload/values/h").asInt() + 1;

        saveDraft(calculated, "{\"value\": " + wrong + "}", trueFalse);
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(50.00));
    }

    @Test
    @DisplayName("HU38-CA4: la opcion multiple muestra opciones distintas y elegir la correcta suma")
    void aCalculatedMultipleChoiceIsAnsweredByIndex() throws Exception {
        final long calculated = createItem(AREA.formatted("CALCULATED_MULTIPLE_CHOICE",
                "{\"formula\": \"b * h\", \"distractor_count\": 3}"));
        final long trueFalse = trueFalseItem();
        compose(calculated, trueFalse);
        openAttempt();

        final JsonNode question = questionOf(studentView(), calculated);
        final BigDecimal correct = BigDecimal.valueOf((long) question.at("/payload/values/b").asInt()
                * question.at("/payload/values/h").asInt());
        final JsonNode options = question.at("/payload/options");
        assertThat(options.size()).isEqualTo(4);
        int correctIndex = -1;
        final List<BigDecimal> shown = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            shown.add(options.get(i).decimalValue());
            if (options.get(i).decimalValue().compareTo(correct) == 0) {
                correctIndex = i;
            }
        }
        assertThat(shown).doesNotHaveDuplicates();
        assertThat(correctIndex).isNotNegative();

        saveDraft(calculated, "{\"selected_index\": " + correctIndex + "}", trueFalse);
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(100.00));
    }

    @Test
    @DisplayName("HU38-CA2, escenario 2: una formula con una variable no declarada es 400 en criterion.formula y no se guarda")
    void anUndeclaredVariableIsRejectedAndNotPersisted() throws Exception {
        final long before = items.count();

        mvc.perform(asTeacher(post(BASE + "/items")).contentType(MediaType.APPLICATION_JSON)
                        .content(AREA.formatted("CALCULATED", "{\"formula\": \"b * h * y\", \"tolerance\": 0}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("criterion.formula")))
                .andExpect(jsonPath("$.message").value(containsString(
                        "item.criterion.calculated.undeclared_variable_in_formula")));

        assertThat(items.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("HU38: una calculada simple en un intento nunca leido cierra igual: el sorteo existe desde que se abrio")
    void anAttemptNeverReadStillCloses() throws Exception {
        final long calculated = createItem("""
                {"type": "CALCULATED_SIMPLE", "statement": "El triple de {x} mas dos",
                 "payload": {"variables": [{"name": "x", "min": 1, "max": 10}]},
                 "criterion": {"formula": "3 * x + 2", "tolerance": 0.01}}
                """);
        final long trueFalse = trueFalseItem();
        compose(calculated, trueFalse);
        openAttempt();

        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.status").value("NO_ANSWERS"))
                // HU62: sin respuestas el alumno no ve nota; el 0 es la nota interna que recibe el motor.
                .andExpect(jsonPath("$.grade").doesNotExist());
        assertThat(gradeOfTheAttempt()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU38 / HU66: el vencimiento de un intento con una calculada corrige, anuncia la nota y queda finalizado")
    void theExpiryOfAnAttemptWithACalculatedIsGraded() throws Exception {
        answeredAttemptWithRightAnswers();

        assertThat(evaluations.expire(attemptId)).isTrue();

        assertThat(gradeOfTheAttempt()).isEqualByComparingTo("100.00");
        assertThat(events()).contains("CHALLENGE_CORRECTED");
        mvc.perform(TestOrganizations.withCorrectionRequestScope(
                        get(BASE + "/attempts/" + attemptId + "/finalized"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.finalized").value(true));
    }

    @Test
    @DisplayName("HU38 / HU16: el despacho del cierre por el motor corrige la calculada con su sorteo")
    void theEngineDispatchOfAnAttemptWithACalculatedIsGraded() throws Exception {
        answeredAttemptWithRightAnswers();
        final UUID contentId = jdbc.queryForObject("SELECT id FROM teoricos.contents WHERE challenge_id = ?",
                UUID.class, challengeId);

        evaluations.dispatch(new ClosureDispatchRequest(attemptId, 1, new ContentBindingDto(contentId, 1)));

        assertThat(gradeOfTheAttempt()).isEqualByComparingTo("100.00");
    }

    /**
     * Un intento con una calculada y una verdadero/falso, abierto, leido y con las dos
     * respuestas correctas guardadas.
     *
     * @return la respuesta guardada para la calculada
     */
    private int answeredAttemptWithRightAnswers() throws Exception {
        final long calculated = createItem(AREA.formatted("CALCULATED", "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        final long trueFalse = trueFalseItem();
        compose(calculated, trueFalse);
        openAttempt();
        final JsonNode question = questionOf(studentView(), calculated);
        final int answer = question.at("/payload/values/b").asInt() * question.at("/payload/values/h").asInt();
        saveDraft(calculated, "{\"value\": " + answer + "}", trueFalse);
        return answer;
    }

    private BigDecimal gradeOfTheAttempt() {
        return jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attemptId);
    }

    private long createItem(final String body) throws Exception {
        final String response = mvc.perform(asTeacher(post(BASE + "/items")).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final JsonNode created = mapper.readTree(response);
        createdItems.add(created.path("item_id").asLong());
        return created.path("item_version_id").asLong();
    }

    private long trueFalseItem() {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        createdItems.add(saved.getId());
        return saved.getLatestVersion().getId();
    }

    private void compose(final long calculated, final long trueFalse) {
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId, List.of(
                new ContentItemRequest(calculated, 1, new BigDecimal("50.00")),
                new ContentItemRequest(trueFalse, 2, new BigDecimal("50.00"))))).contentId();
        copies.put(calculated, ComposedCopies.versionIn(jdbc, contentId, calculated));
        copies.put(trueFalse, ComposedCopies.versionIn(jdbc, contentId, trueFalse));
    }

    private void openAttempt() throws Exception {
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attemptId, challengeId, STUDENT)))
                .andExpect(status().isCreated());
    }

    private JsonNode studentView() throws Exception {
        return mapper.readTree(mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    /** La pregunta de la vista que corresponde a una version del banco: la de su copia (HU50). */
    private JsonNode questionOf(final JsonNode view, final long versionId) {
        for (final JsonNode question : view.path("questions")) {
            if (question.path("item_version_id").asLong() == copies.get(versionId)) {
                return question;
            }
        }
        throw new AssertionError("La vista no trae la pregunta " + versionId);
    }

    private void saveDraft(final long calculated, final String response, final long trueFalse) throws Exception {
        mvc.perform(asStudent(put(BASE + "/attempts/" + attemptId + "/draft"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"answers": [{"item_version_id": %d, "response": %s},
                                             {"item_version_id": %d, "response": {"value": true}}]}
                                """.formatted(copies.get(calculated), response, copies.get(trueFalse))))
                .andExpect(status().isOk());
    }

    private Integer drawsOfAttempt() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.calculated_item_draw WHERE delivery_id = ?",
                Integer.class, attemptId);
    }

    private List<String> events() {
        return outbox.findAll().stream().filter(event -> attemptId.toString().equals(event.getKafkaKey()))
                .map(OutboxEventEntity::getEventType).toList();
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

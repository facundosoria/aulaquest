package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.CalculatedItemDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CalculatedItemDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CalculatedDrawService;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.services.GradingService;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU38, tareas de testing sobre el intento real (H2, servicios y transacciones reales):
 *
 * <ul>
 *   <li>#3077: el sorteo persistido es el que ve el alumno y el mismo con el que se
 *       corrige; la correccion no vuelve a sortear (CA3, escenario 3).</li>
 *   <li>#3106: si el intento no tiene su sorteo persistido, la correccion falla de forma
 *       explicita, sin nota inventada, sin dejar nada a medias y sin mostrar ids
 *       internos.</li>
 * </ul>
 *
 * <p>Contenido: una calculada {@code b * h} de 50 puntos y una verdadero/falso de 50.</p>
 */
@SpringBootTest
class CalculatedAttemptIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "2fd7d4dd-2c0b-51c6-b1cf-99f2105175f8";

    private static final String VARIABLES = """
            {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                           {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private CalculatedItemDrawRepository drawRows;

    @Autowired
    private CalculatedDrawService draws;

    @Autowired
    private DraftAttemptRepository drafts;

    @Autowired
    private EvaluationService evaluations;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    private MockMvc mvc;
    private String teacher;
    private UUID challengeId;
    private UUID attemptId;
    private long trueFalse;
    private final List<Long> createdItems = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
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
        for (final Long id : createdItems) {
            ComposedCopies.deleteCopiesOf(jdbc, id);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", id);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", id);
        }
    }

    // ---------------------------------------------------------------- #3077

    @Test
    @DisplayName("#3077 - Escenario 3: el alumno ve exactamente los valores persistidos, y releer no sortea de nuevo")
    void theStudentSeesThePersistedDraw() throws Exception {
        final long calculated = startWith(calculated(ItemType.CALCULATED, "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        final CalculatedDrawResult persisted = draws.find(attemptId, calculated).orElseThrow();

        final JsonNode first = questionOf(studentView(), calculated);
        final JsonNode second = questionOf(studentView(), calculated);

        assertThat(first.at("/payload/values/b").decimalValue()).isEqualByComparingTo(persisted.variableValues().get("b"));
        assertThat(first.at("/payload/values/h").decimalValue()).isEqualByComparingTo(persisted.variableValues().get("h"));
        assertThat(second).isEqualTo(first);
        assertThat(drawCount()).isEqualTo(1);
        assertThat(draws.find(attemptId, calculated).orElseThrow()).isEqualTo(persisted);
    }

    @Test
    @DisplayName("#3077 - CA3: el resultado esperado de la correccion es el que resulta de los valores que vio el alumno")
    void theCorrectionExpectsTheResultOfTheValuesTheStudentSaw() throws Exception {
        final long calculated = startWith(calculated(ItemType.CALCULATED, "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        final JsonNode question = questionOf(studentView(), calculated);
        final int shown = question.at("/payload/values/b").asInt() * question.at("/payload/values/h").asInt();

        answer(calculated, "{\"value\": " + shown + "}");

        submit().andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00));
        assertThat(pointsObtainedBy(calculated)).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("#3077 - Escenario 3: la correccion usa el sorteo persistido y no sortea otro (si el guardado cambia, manda el guardado)")
    void theCorrectionFollowsThePersistedDrawAndNeverRedraws() throws Exception {
        final long calculated = startWith(calculated(ItemType.CALCULATED, "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        studentView();
        replaceDraw(calculated, "{\"b\": 2, \"h\": 3}", null);

        answer(calculated, "{\"value\": 6}");

        submit().andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00));
        assertThat(drawCount()).as("la correccion no agrega otro sorteo").isEqualTo(1);
    }

    @Test
    @DisplayName("#3077 - Opcion multiple: las opciones persistidas son las que ve el alumno y contra las que se corrige")
    void theMultipleChoiceUsesThePersistedOptions() throws Exception {
        final long calculated = startWith(calculated(ItemType.CALCULATED_MULTIPLE_CHOICE, "{\"formula\": \"b * h\"}"));
        final CalculatedDrawResult persisted = draws.find(attemptId, calculated).orElseThrow();
        final JsonNode shown = questionOf(studentView(), calculated).at("/payload/options");

        assertThat(shown.size()).isEqualTo(persisted.options().size());
        for (int i = 0; i < shown.size(); i++) {
            assertThat(shown.get(i).decimalValue()).isEqualByComparingTo(persisted.options().get(i));
        }

        final BigDecimal correct = persisted.variableValues().get("b").multiply(persisted.variableValues().get("h"));
        answer(calculated, "{\"selected_index\": " + indexOf(persisted.options(), correct) + "}");
        submit().andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00));
    }

    // ---------------------------------------------------------------- #3106

    @Test
    @DisplayName("#3106 - Sin sorteo persistido la entrega falla con 500 explicito, sin ids internos en la respuesta")
    void submittingWithoutDrawFailsExplicitly() throws Exception {
        final long calculated = attemptWithLostDraw();

        submit().andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value(containsString("sorteo")))
                .andExpect(jsonPath("$.message").value(not(containsString(attemptId.toString()))))
                .andExpect(jsonPath("$.message").value(not(containsString(String.valueOf(calculated)))));
    }

    @Test
    @DisplayName("#3106 - Sin nota inventada: no queda evaluacion, ni evento, ni intento cerrado, y el borrador sigue intacto")
    void aFailedCorrectionLeavesNothingBehind() throws Exception {
        attemptWithLostDraw();

        submit().andExpect(status().isInternalServerError());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.evaluation WHERE delivery_id = ?",
                Long.class, attemptId)).as("no se guarda la evaluacion").isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event WHERE kafka_key = ?",
                Long.class, attemptId.toString())).as("no se anuncia ni la nota ni el cierre").isZero();
        final DraftAttemptEntity draft = drafts.findByDeliveryId(attemptId).orElseThrow();
        assertThat(draft.isClosed()).as("el intento no queda cerrado").isFalse();
        assertThat(draft.getAnswers()).as("las respuestas del alumno no se pierden").isNotNull();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.submitted").value(false));
    }

    @Test
    @DisplayName("#3106 - Los ids del intento y de la pregunta van al log, para diagnosticar sin exponerlos")
    void theIdsGoToTheLog() throws Exception {
        final long calculated = attemptWithLostDraw();
        final Logger logger = (Logger) LoggerFactory.getLogger(GradingService.class);
        final ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);
        try {
            submit().andExpect(status().isInternalServerError());
        } finally {
            logger.detachAppender(captured);
        }

        assertThat(captured.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains(attemptId.toString()).contains(String.valueOf(calculated)));
    }

    @Test
    @DisplayName("#3106 - El vencimiento (HU66) tambien falla explicito y no cierra el intento con una nota inventada")
    void expiringWithoutDrawAlsoFailsExplicitly() throws Exception {
        attemptWithLostDraw();

        assertThatThrownBy(() -> evaluations.expire(attemptId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(500));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.evaluation WHERE delivery_id = ?",
                Long.class, attemptId)).isZero();
    }

    @Test
    @DisplayName("#3106 - Como no queda nada a medias, restaurado el sorteo la misma entrega se puede reintentar")
    void onceTheDrawIsBackTheSubmitSucceeds() throws Exception {
        final long calculated = attemptWithLostDraw();
        submit().andExpect(status().isInternalServerError());

        replaceDraw(calculated, "{\"b\": 4, \"h\": 5}", null);

        submit().andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00));
    }

    @Test
    @DisplayName("HU38 review: si el sorteo de una calculada falla tras 50 intentos, start devuelve 422 con el itemVersionId")
    void startReturns422WithItemVersionIdWhenDrawFails() throws Exception {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Raiz cuadrada de x={x}", ItemType.CALCULATED,
                "{\"variables\": [{\"name\": \"x\", \"min\": -5, \"max\": -1, \"type\": \"INTEGER\"}]}",
                "{\"formula\": \"sqrt(x)\", \"tolerance\": 0.01}", now);
        final ItemEntity saved = items.save(item);
        createdItems.add(saved.getId());
        final long failingVersionId = saved.getLatestVersion().getId();

        final ItemEntity tfItem = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        tfItem.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity savedTf = items.save(tfItem);
        createdItems.add(savedTf.getId());

        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId, List.of(
                new ContentItemRequest(failingVersionId, 1, new BigDecimal("50.00")),
                new ContentItemRequest(savedTf.getLatestVersion().getId(), 2, new BigDecimal("50.00"))))).contentId();
        // HU50: el sorteo es de la copia que usa el contenido, y es la que nombra el 422.
        final long failingCopyId = ComposedCopies.versionIn(jdbc, contentId, failingVersionId);

        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attemptId, challengeId, STUDENT)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(containsString("itemVersionId=" + failingCopyId)));
    }

    /**
     * Un intento abierto, leido y con respuestas (20 para la calculada, que con el sorteo
     * restaurado b=4, h=5 es la correcta), al que despues se le pierde el sorteo.
     */
    private long attemptWithLostDraw() throws Exception {
        final long calculated = startWith(calculated(ItemType.CALCULATED, "{\"formula\": \"b * h\", \"tolerance\": 0}"));
        studentView();
        answer(calculated, "{\"value\": 20}");
        jdbc.update("DELETE FROM teoricos.calculated_item_draw WHERE delivery_id = ? AND item_version_id = ?",
                attemptId, calculated);
        return calculated;
    }

    private long calculated(final ItemType type, final String criterion) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Area de base {b} y altura {h}", type, VARIABLES, criterion, now);
        final ItemEntity saved = items.save(item);
        createdItems.add(saved.getId());
        return saved.getLatestVersion().getId();
    }

    /**
     * Compone la calculada con una verdadero/falso y abre el intento.
     *
     * @param calculated la version del banco de la calculada
     * @return la version de su copia en el contenido, que es la que ve y responde el alumno (HU50)
     */
    private long startWith(final long calculated) throws Exception {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        createdItems.add(saved.getId());
        final long bankTrueFalse = saved.getLatestVersion().getId();
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId, List.of(
                new ContentItemRequest(calculated, 1, new BigDecimal("50.00")),
                new ContentItemRequest(bankTrueFalse, 2, new BigDecimal("50.00"))))).contentId();
        trueFalse = ComposedCopies.versionIn(jdbc, contentId, bankTrueFalse);
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attemptId, challengeId, STUDENT)))
                .andExpect(status().isCreated());
        return ComposedCopies.versionIn(jdbc, contentId, calculated);
    }

    private void replaceDraw(final long versionId, final String values, final String options) {
        jdbc.update("DELETE FROM teoricos.calculated_item_draw WHERE delivery_id = ? AND item_version_id = ?",
                attemptId, versionId);
        drawRows.saveAndFlush(CalculatedItemDrawEntity.builder().deliveryId(attemptId).itemVersionId(versionId)
                .variableValues(values).options(options).createdAt(Instant.now()).build());
    }

    private JsonNode studentView() throws Exception {
        return mapper.readTree(mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static JsonNode questionOf(final JsonNode view, final long versionId) {
        for (final JsonNode question : view.path("questions")) {
            if (question.path("item_version_id").asLong() == versionId) {
                return question;
            }
        }
        throw new AssertionError("La vista no trae la pregunta " + versionId);
    }

    private void answer(final long calculated, final String response) throws Exception {
        mvc.perform(asStudent(put(BASE + "/attempts/" + attemptId + "/draft"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"answers": [{"item_version_id": %d, "response": %s},
                                             {"item_version_id": %d, "response": {"value": true}}]}
                                """.formatted(calculated, response, trueFalse)))
                .andExpect(status().isOk());
    }

    private ResultActions submit() throws Exception {
        return mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")));
    }

    private Integer drawCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.calculated_item_draw WHERE delivery_id = ?",
                Integer.class, attemptId);
    }

    private BigDecimal pointsObtainedBy(final long versionId) {
        return jdbc.queryForObject("SELECT ei.points_obtained FROM teoricos.evaluation_item ei "
                + "JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                + "JOIN teoricos.content_items ci ON ci.id = ei.content_item_id "
                + "WHERE e.delivery_id = ? AND ci.item_version_id = ?", BigDecimal.class, attemptId, versionId);
    }

    private static int indexOf(final List<BigDecimal> options, final BigDecimal value) {
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).compareTo(value) == 0) {
                return i;
            }
        }
        throw new AssertionError("La correcta no esta entre las opciones persistidas");
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

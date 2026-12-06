package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU52 (CI-68) de punta a punta sobre H2: el alumno abre la pregunta y guarda su borrador sobre la
 * version compuesta, el profesor publica una version nueva de la copia (HU48) y despues el alumno
 * entrega. La entrega se corrige con el criterio vigente y sigue registrando la version que vio.
 *
 * <p>Es el test que frena el riesgo de la HU: si alguien vuelve a corregir con la version vista
 * ("por estampa"), {@link #ca1LateSubmissionIsGradedWithTheFixedKey()} queda en rojo.</p>
 */
@SpringBootTest
class CurrentCriterionGradingIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "700ca437-f822-5b06-9aff-ac0d6654a108";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    private MockMvc mvc;
    private String teacher;
    private Long bankItemId;
    private Long bankVersionId;
    private UUID challenge;
    private UUID attempt;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        challenge = UUID.randomUUID();
        attempt = UUID.randomUUID();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attempt);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attempt);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attempt);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)", attempt.toString(), challenge.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        if (bankItemId != null) {
            jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE id = ? OR source_item_id = ?)", bankItemId, bankItemId);
            ComposedCopies.deleteCopiesOf(jdbc, bankItemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", bankItemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", bankItemId);
        }
    }

    @Test
    @DisplayName("HU52-CA1, escenario 1 (CI-68): vio la clave mal cargada, el profesor la arregla y la entrega posterior sale bien")
    void ca1LateSubmissionIsGradedWithTheFixedKey() throws Exception {
        // La clave del banco esta mal: Java compila a bytecode, no a nativo.
        final long seen = composeWith(ItemType.TRUE_FALSE, "Java compila a nativo", "{}", "{\"correct_value\":true}");
        openAndAnswer(seen, "{\"value\": false}");

        assertThat(edit(seen, """
                {"type": "TRUE_FALSE", "statement": "Java compila a nativo",
                 "payload": {}, "criterion": {"correct_value": false}}
                """)).isEqualTo("RECALCULATION");
        submit();

        assertThat(gradeOf(attempt)).as("la revision 1 ya sale con la clave arreglada").isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68, HU48): opcion multiple reordenada al arreglar la clave; el indice visto se traduce por id")
    void ca1ReorderedOptionsAreFollowedByTheirIds() throws Exception {
        final long seen = composeWith(ItemType.MULTIPLE_CHOICE, "Que lenguaje compila a bytecode?",
                "{\"options\":[\"Java\",\"Go\",\"C\"]}", "{\"correct_index\":1}");
        // El alumno marca Java, la posicion 0 de lo que vio.
        openAndAnswer(seen, "{\"selected_index\": 0}");

        assertThat(edit(seen, """
                {"type": "MULTIPLE_CHOICE", "statement": "Que lenguaje compila a bytecode?",
                 "payload": {"options": ["C", "Go", "Java"]}, "criterion": {"correct_index": 2}}
                """)).isEqualTo("RECALCULATION");
        submit();

        assertThat(gradeOf(attempt)).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68): palabra perdida sin ids, el profesor reordena las opciones y la respuesta correcta sigue valiendo")
    void aMissingWordReorderedAfterOpeningIsGradedOnWhatTheStudentSaw() throws Exception {
        final long seen = composeWith(ItemType.MISSING_WORD, "Complete",
                "{\"text\":\"Java compila a ___\",\"gaps\":[{\"options\":[\"bytecode\",\"nativo\"]}]}",
                "{\"gaps\":[{\"correct_index\":0}]}");
        // El alumno elige bytecode, la posicion 0 de lo que vio.
        openAndAnswer(seen, "{\"selected_indexes\": [0]}");

        edit(seen, """
                {"type": "MISSING_WORD", "statement": "Complete",
                 "payload": {"text": "Java compila a ___", "gaps": [{"options": ["nativo", "bytecode"]}]},
                 "criterion": {"gaps": [{"correct_index": 1}]}}
                """);
        submit();

        assertThat(gradeOf(attempt)).as("leida sobre el orden nuevo, la posicion 0 seria nativo")
                .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52-CA2, escenario 2 (CI-68, CI-53): la entrega sigue registrando la version que vio el alumno")
    void ca2TheSubmissionKeepsTheSeenVersion() throws Exception {
        final long seen = composeWith(ItemType.TRUE_FALSE, "Java compila a nativo", "{}", "{\"correct_value\":true}");
        openAndAnswer(seen, "{\"value\": false}");
        edit(seen, """
                {"type": "TRUE_FALSE", "statement": "Java compila a nativo",
                 "payload": {}, "criterion": {"correct_value": false}}
                """);
        submit();

        final JsonNode snapshot = mapper.readTree(jdbc.queryForObject(
                "SELECT answers_snapshot FROM teoricos.evaluation WHERE delivery_id = ?", String.class, attempt));
        assertThat(snapshot.get(0).path("item_version_id").asLong()).as("answers_snapshot").isEqualTo(seen);
        final long current = jdbc.queryForObject("SELECT MAX(id) FROM teoricos.item_versions WHERE item_id = ?",
                Long.class, itemOf(seen));
        assertThat(current).as("la version vigente es otra").isNotEqualTo(seen);
        mvc.perform(asUser(get(BASE + "/attempts/" + attempt + "/result"), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].item_version_id").value(seen))
                .andExpect(jsonPath("$.items[0].points_obtained").value(100.0));
    }

    @Test
    @DisplayName("HU52 escenario 3 (CI-68): una errata en el enunciado no cambia la nota")
    void scenario3StatementErratumKeepsTheGrade() throws Exception {
        final long seen = composeWith(ItemType.TRUE_FALSE, "Java compila a bytcode", "{}", "{\"correct_value\":true}");
        openAndAnswer(seen, "{\"value\": true}");

        assertThat(edit(seen, """
                {"type": "TRUE_FALSE", "statement": "Java compila a bytecode",
                 "payload": {}, "criterion": {"correct_value": true}}
                """)).isEqualTo("ERRATUM");
        submit();

        assertThat(gradeOf(attempt)).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 escenario 3 (CI-68, HU48): una errata en el texto de un elemento de ordenar no cambia la nota")
    void scenario3OrderingTextErratumKeepsTheGrade() throws Exception {
        final long seen = composeWith(ItemType.ORDERING, "Ordene las fases de la compilacion",
                "{\"items\":[\"Lexico\",\"Sintactico\",\"Semantico\"]}",
                "{\"order\":[\"Lexico\",\"Sintactico\",\"Semantico\"]}");
        openAndAnswer(seen, "{\"order\": [\"Lexico\", \"Sintactico\", \"Semantico\"]}");

        assertThat(edit(seen, """
                {"type": "ORDERING", "statement": "Ordene las fases de la compilacion",
                 "payload": {"items": ["Lexico", "Sintactico", "Semántico"]},
                 "criterion": {"order": ["Lexico", "Sintactico", "Semántico"]}}
                """)).isEqualTo("ERRATUM");
        submit();

        assertThat(gradeOf(attempt)).as("sin traducir por id, el texto viejo no coincidiria con la clave vigente")
                .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52-CA3 (CI-68, D5): la entrega tardia emite una sola correccion, sin revision extra")
    void ca3TheLateSubmissionEmitsASingleCorrection() throws Exception {
        final long seen = composeWith(ItemType.TRUE_FALSE, "Java compila a nativo", "{}", "{\"correct_value\":true}");
        openAndAnswer(seen, "{\"value\": false}");
        edit(seen, """
                {"type": "TRUE_FALSE", "statement": "Java compila a nativo",
                 "payload": {}, "criterion": {"correct_value": false}}
                """);
        submit();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event WHERE kafka_key = ? "
                + "AND event_type = 'CHALLENGE_CORRECTED'", Integer.class, attempt.toString())).isEqualTo(1);
        final JsonNode envelope = mapper.readTree(jdbc.queryForObject("SELECT payload FROM teoricos.outbox_event "
                + "WHERE kafka_key = ? AND event_type = 'CHALLENGE_CORRECTED'", String.class, attempt.toString()));
        assertThat(envelope.path("payload").path("quality").decimalValue()).as("la unica nota emitida es la correcta")
                .isEqualByComparingTo("100.00");
    }

    /**
     * Da de alta la pregunta en el banco, compone un contenido con ella y devuelve la version de
     * la copia que quedo en el contenido: la que va a ver el alumno.
     */
    private long composeWith(final ItemType type, final String statement, final String payload,
                             final String criterion) throws Exception {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion(statement, type, payload, criterion, now);
        final ItemEntity saved = items.save(item);
        bankItemId = saved.getId();
        bankVersionId = saved.getLatestVersion().getId();
        final String response = mvc.perform(asUser(post(BASE + "/contents"), teacher, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"challenge_id": "%s",
                                 "items": [{"item_version_id": %d, "order": 1, "points": 100.00}]}
                                """.formatted(challenge, bankVersionId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final UUID contentId = UUID.fromString(mapper.readTree(response).path("content_id").asText());
        return ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
    }

    /** El motor abre el intento, el alumno lee las preguntas y guarda su borrador sobre la version vista. */
    private void openAndAnswer(final long seenVersionId, final String response) throws Exception {
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attempt, challenge, STUDENT)))
                .andExpect(status().isCreated());
        mvc.perform(asUser(get(BASE + "/attempts/" + attempt + "/student-view"), STUDENT, "STUDENT"))
                .andExpect(status().isOk());
        mvc.perform(asUser(put(BASE + "/attempts/" + attempt + "/draft"), STUDENT, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"answers": [{"item_version_id": %d, "response": %s}]}
                                """.formatted(seenVersionId, response)))
                .andExpect(status().isOk());
    }

    /** El profesor publica una version nueva de la copia (HU48) y devuelve su clasificacion. */
    private String edit(final long seenVersionId, final String body) throws Exception {
        final String response = mvc.perform(asUser(put(BASE + "/items/" + itemOf(seenVersionId)), teacher, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON).content(ConfirmedEdits.confirmed(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response).path("edit_classification").asText();
    }

    private void submit() throws Exception {
        mvc.perform(asUser(post(BASE + "/attempts/" + attempt + "/submit"), STUDENT, "STUDENT"))
                .andExpect(status().isOk());
    }

    private BigDecimal gradeOf(final UUID attemptId) {
        return jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attemptId);
    }

    private long itemOf(final long versionId) {
        return jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class, versionId);
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder request,
                                                        final String userId, final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, userId).header(IdentityHeaders.USER_ROLES, role);
    }
}

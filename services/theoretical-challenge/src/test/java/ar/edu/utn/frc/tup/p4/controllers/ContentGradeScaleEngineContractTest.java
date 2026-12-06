package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU71 - CA4 y escenario 3: con escala 10, {@code CHALLENGE_CORRECTED} y
 * {@code GET /attempts/{id}/correction} siguen yendo de 0 a 100.
 *
 * <p>El motor valida {@code quality} de 0 a 100 con 2 decimales, asi que la escala
 * nunca le llega (D15): el contrato con el motor no cambia. Estos tests lo fijan
 * desde el lado del motor, sobre las filas reales del outbox y la lectura de respaldo:
 * la misma nota, los mismos campos y el mismo sobre en las dos escalas. El alumno,
 * en cambio, recibe la escala junto a la nota para que el front la divida.</p>
 */
@SpringBootTest
class ContentGradeScaleEngineContractTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "3af08143-927e-5d2e-bb8b-e2a7e45faafc";

    /** Los campos del contrato con el motor, exactos: nada de mas, nada de menos. */
    private static final Set<String> CORRECTED_FIELDS = Set.of("attempt_id", "quality", "status");
    /** El GET de respaldo usa las mismas claves snake_case que el evento. */
    // HU54 suma la revision y su ultima rectificacion; la escala sigue sin viajar.
    private static final Set<String> CORRECTION_BACKUP_FIELDS = Set.of("attempt_id", "quality", "status",
            "grade_revision", "audit_id", "rectified_at", "reason", "performed_by_user_id");
    private static final Set<String> FINALIZED_FIELDS = Set.of("attempt_id", "submitted_at");
    private static final Set<String> CONTENT_FIELDS = Set.of("challenge_id", "content_id");
    /** HU112: the envelope gained organization_id (additive; event_version stays 1). */
    private static final Set<String> ENVELOPE_FIELDS =
            Set.of("event_id", "event_type", "event_version", "timestamp", "producer", "organization_id", "payload");

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private EvaluationService evaluations;
    @Autowired
    private ItemRepository items;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private JsonMapper mapper;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String teacher;
    private final List<Long> itemIds = new ArrayList<>();
    private Long heavy;
    private Long light;
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();

    /**
     * Dos preguntas de verdadero o falso que valen 87,55 y 12,45: responder bien solo la
     * primera da 87,55, la nota del escenario 3, cuya division por 10 (8,755) necesita un
     * tercer decimal.
     */
    @BeforeEach
    void twoQuestionsWorth8755And1245() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        heavy = question("Java compila a bytecode");
        light = question("La JVM interpreta bytecode");
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        for (final UUID attempt : attempts) {
            jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                    + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attempt);
            jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attempt);
            jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attempt);
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", attempt.toString());
        }
        for (final UUID challenge : challenges) {
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
            jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
            jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        }
        for (final Long item : itemIds) {
            ComposedCopies.deleteCopiesOf(jdbc, item);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", item);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", item);
        }
    }

    /**
     * Escenario 3 y CA4, para cada combinacion de respuestas y las dos escalas: el evento y
     * la lectura de respaldo llevan la nota sobre 100, con los mismos campos; el resultado
     * del alumno lleva la misma nota mas la escala.
     *
     * @param scale    la escala del contenido
     * @param heavyOk  si la pregunta de 87,55 se responde bien
     * @param lightOk  si la pregunta de 12,45 se responde bien
     * @param expected la nota sobre 100
     */
    @ParameterizedTest(name = "escala {0}, respuestas {1}/{2} -> {3}")
    @CsvSource({
        "10, true, false, 87.55", "100, true, false, 87.55",
        "10, true, true, 100.00", "100, true, true, 100.00",
        "10, false, true, 12.45", "100, false, true, 12.45",
        "10, false, false, 0.00", "100, false, false, 0.00"})
    @DisplayName("Escenario 3 / CA4: el motor recibe la nota sobre 100 en cualquier escala")
    void theEngineGetsTheGradeOverAHundredInEveryScale(final int scale, final boolean heavyOk,
                                                       final boolean lightOk, final String expected)
            throws Exception {
        final UUID attempt = open(compose(scale));
        answer(attempt, heavyOk, lightOk);

        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit"))).andExpect(status().isOk());

        // El evento en el outbox, exactamente como sale a Kafka.
        final JsonNode corrected = payloadOf(attempt, "CHALLENGE_CORRECTED");
        assertEquals(CORRECTED_FIELDS, fieldsOf(corrected));
        assertEquals(attempt.toString(), corrected.get("attempt_id").asText());
        assertEquals("COMPLETED", corrected.get("status").asText());
        assertGradeOverAHundred(expected, corrected.get("quality"));

        // La lectura de respaldo del motor (HU68): la misma nota, con los campos del wire HTTP.
        final JsonNode backup = mapper.readTree(mvc.perform(asEngine(get(BASE + "/attempts/" + attempt + "/correction")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(CORRECTION_BACKUP_FIELDS, fieldsOf(backup));
        assertGradeOverAHundred(expected, backup.get("quality"));

        // El alumno: la misma nota sobre 100, y la escala para que el front la divida.
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(new BigDecimal(expected).doubleValue()))
                .andExpect(jsonPath("$.grade_scale").value(scale));
    }

    /**
     * El escenario 3 exacto: 87,55 sobre 100 en escala 10. El servicio no divide ni
     * redondea: 8,755 tiene un tercer decimal que el motor rechazaria, y redondear es
     * tarea del front (muestra 8,76).
     */
    @Test
    @DisplayName("Escenario 3: con escala 10 el motor recibe 87,55 y el alumno recibe 87,55 con la escala 10")
    void scenario3TheEngineGets8755AndTheStudentGetsTheScaleToDivide() throws Exception {
        final UUID attempt = open(compose(10));
        answer(attempt, true, false);

        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(87.55))
                .andExpect(jsonPath("$.grade_scale").value(10));

        final JsonNode quality = payloadOf(attempt, "CHALLENGE_CORRECTED").get("quality");
        assertEquals("87.55", quality.decimalValue().toPlainString());
    }

    /**
     * Un intento que vence el motor (HU66) se corrige por el mismo camino: con escala 10
     * la nota sale igual sobre 100.
     */
    @Test
    @DisplayName("CA4: un intento vencido por el motor con escala 10 tambien sale sobre 100")
    void anExpiredAttemptInScaleTenAlsoGoesOutOverAHundred() throws Exception {
        final UUID attempt = open(compose(10));
        answer(attempt, true, false);

        assertTrue(evaluations.expire(attempt));

        final JsonNode corrected = payloadOf(attempt, "CHALLENGE_CORRECTED");
        assertEquals(CORRECTED_FIELDS, fieldsOf(corrected));
        assertGradeOverAHundred("87.55", corrected.get("quality"));
        mvc.perform(asEngine(get(BASE + "/attempts/" + attempt + "/correction")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quality").value(87.55))
                .andExpect(jsonPath("$.grade_scale").doesNotExist());
    }

    /**
     * El resto de lo que recibe el motor tampoco cambia: el evento del contenido,
     * el de la entrega y el sobre de cada evento conservan exactamente sus campos.
     *
     * @param scale la escala del contenido
     */
    @ParameterizedTest(name = "escala {0}")
    @ValueSource(ints = {10, 100})
    @DisplayName("CA4: los demas eventos al motor y el sobre no cambian con la escala")
    void theOtherEventsAndTheEnvelopeDoNotChangeWithTheScale(final int scale) throws Exception {
        final UUID challenge = compose(scale);
        final UUID attempt = open(challenge);
        answer(attempt, true, true);
        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit"))).andExpect(status().isOk());

        assertEquals(CONTENT_FIELDS, fieldsOf(payloadOf(challenge, "THEORETICAL_CONTENT_PERSISTED")));
        assertEquals(FINALIZED_FIELDS, fieldsOf(payloadOf(attempt, "ATTEMPT_FINALIZED")));
        for (final OutboxEventEntity event : eventsOf(attempt)) {
            final JsonNode envelope = mapper.readTree(event.getPayload());
            assertEquals(ENVELOPE_FIELDS, fieldsOf(envelope), event.getEventType());
            assertEquals(1, envelope.get("event_version").asInt(), event.getEventType());
        }
    }

    // El motor rechaza cualquier nota fuera de 0..100 o con mas de 2 decimales.
    private static void assertGradeOverAHundred(final String expected, final JsonNode quality) {
        final BigDecimal value = quality.decimalValue();
        assertEquals(0, new BigDecimal(expected).compareTo(value), "quality " + value);
        assertTrue(value.signum() >= 0 && value.compareTo(new BigDecimal("100")) <= 0, "fuera de 0..100: " + value);
        assertTrue(value.stripTrailingZeros().scale() <= 2, "mas de 2 decimales: " + value);
    }

    private static Set<String> fieldsOf(final JsonNode node) {
        return new TreeSet<>(node.propertyNames());
    }

    private JsonNode payloadOf(final UUID key, final String eventType) {
        final List<OutboxEventEntity> found = eventsOf(key).stream()
                .filter(event -> eventType.equals(event.getEventType())).toList();
        assertEquals(1, found.size(), "eventos " + eventType + " de " + key);
        return mapper.readTree(found.get(0).getPayload()).get("payload");
    }

    private List<OutboxEventEntity> eventsOf(final UUID key) {
        return outbox.findAll().stream().filter(event -> key.toString().equals(event.getKafkaKey())).toList();
    }

    private Long question(final String statement) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        itemIds.add(saved.getId());
        return saved.getLatestVersion().getId();
    }

    private UUID compose(final int scale) {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(heavy, 1, new BigDecimal("87.55")),
                new ContentItemRequest(light, 2, new BigDecimal("12.45"))), scale));
        return challenge;
    }

    private UUID open(final UUID challenge) throws Exception {
        final UUID attempt = UUID.randomUUID();
        attempts.add(attempt);
        mvc.perform(asEngine(post(BASE + "/attempts"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72, "closes_at": null}
                                """.formatted(attempt, challenge, STUDENT)))
                .andExpect(status().isCreated());
        return attempt;
    }

    private void answer(final UUID attempt, final boolean heavyOk, final boolean lightOk) throws Exception {
        // El borrador se guarda solo despues de leer las preguntas (CI-53), como hace el front.
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(put(BASE + "/attempts/" + attempt + "/draft"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"answers": [{"item_version_id": %s, "response": {"value": %s}},
                                             {"item_version_id": %s, "response": {"value": %s}}]}
                                """.formatted(copyIn(attempt, heavy), heavyOk, copyIn(attempt, light), lightOk)))
                .andExpect(status().isOk());
    }

    /**
     * HU50 (CI-72): el alumno responde la copia que tiene el contenido de su intento,
     * no la version del banco.
     *
     * @param attempt       el intento
     * @param bankVersionId la version del banco que se eligio al componer
     * @return la version de la copia en el contenido del intento
     */
    private long copyIn(final UUID attempt, final long bankVersionId) {
        final UUID contentId = jdbc.queryForObject("SELECT content_id FROM teoricos.draft_attempt WHERE delivery_id = ?",
                UUID.class, attempt);
        return ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
    }

    private static MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                IdentityHeaders.PRINCIPAL_TYPE_SERVICE).header(IdentityHeaders.SERVICE_ID, ENGINE)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST));
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

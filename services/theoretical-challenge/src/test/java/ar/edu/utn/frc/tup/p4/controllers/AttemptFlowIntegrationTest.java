package ar.edu.utn.frc.tup.p4.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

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
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import io.micrometer.core.instrument.MeterRegistry;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.IntegrityEvaluationJobs;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePort;
import ar.edu.utn.frc.tup.p4.services.StudentCorrectionReleasePortStub;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU65 y HU68 de punta a punta sobre H2: el motor abre el intento, el alumno lo lee,
 * guarda, entrega y ve su nota, y el motor tiene sus lecturas de respaldo.
 */
@SpringBootTest
class AttemptFlowIntegrationTest {
    /** H-07: la fecha de los lotes es la del reloj del servidor; una fija queda fuera de la ventana. */
    private static final String CLIENT_TS = Instant.now().toString();

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private IntegrityEvaluationJobs integrityJobs;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private UUID challengeId;
    private UUID attemptId;
    private Long versionId;
    private Long itemId;

    @Autowired
    private MeterRegistry metrics;

    /** HU74: el Motor de mentira que decide la liberacion de la correccion. */
    @Autowired
    private StudentCorrectionReleasePortStub releases;

    @BeforeEach
    void aChallengeWithOneTrueFalseQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        final String teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        itemId = saved.getId();
        final Long bankVersionId = saved.getLatestVersion().getId();
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(bankVersionId, 1, new BigDecimal("100.00"))))).contentId();
        // HU50: el alumno ve y responde la copia del contenido, no la version del banco.
        versionId = ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
    }

    /** HU74: el profesor eligio NEVER en el desafio del Motor: el alumno ve solo la nota. */
    private void hideTheCorrection() {
        releases.answer(new StudentCorrectionReleasePort.Decision(
                StudentCorrectionReleasePort.CorrectionRelease.NEVER, false));
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        releases.reset();
        jdbc.update("DELETE FROM teoricos.integrity_flag WHERE attempt_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.attempt_telemetry_event WHERE attempt_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)",
                attemptId.toString(), challengeId.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challengeId);
        ComposedCopies.deleteCopiesOf(jdbc, itemId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
    }

    @Test
    @DisplayName("HU113 CA2, CA3, CA6 y BDD3: el dueño ingesta, cierra y no recibe telemetría")
    void telemetryAcceptsOnlyTheOwnerWhileTheAttemptIsOpen() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        final String path = BASE + "/attempts/" + attemptId + "/telemetry";
        final String body = "{\"events\":[{\"seq\":17,\"type\":\"PASTE\","
                + "\"client_ts\":\"" + CLIENT_TS + "\",\"item_version_id\":" + versionId
                + ",\"data\":{\"length\":600,\"internal\":false}}]}";
        mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.accepted").value(1));
        mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.accepted").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.attempt_telemetry_event WHERE attempt_id = ?",
                Integer.class, attemptId)).isEqualTo(1);
        mvc.perform(asStudent("99999999-9999-4999-8999-000000000008", post(path).contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isNotFound());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk());
        // ITG-03: el cierre solo encola la evaluacion; el scheduler esta apagado en test, se corre el lote a mano.
        integrityJobs.runBatch();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.integrity_flag "
                + "WHERE attempt_id = ? AND code = 'EXTERNAL_PASTE' AND status = 'OPEN'", Integer.class, attemptId))
                .isEqualTo(1);
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events").doesNotExist())
                .andExpect(jsonPath("$.integrity_flags").doesNotExist());
        assertThat(eventsOf(attemptId)).extracting(OutboxEventEntity::getEventType)
                .contains("CHALLENGE_CORRECTED");
        mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.attempt_telemetry_event WHERE attempt_id = ?",
                Integer.class, attemptId)).isEqualTo(1);
        mvc.perform(asStudentRole(STUDENT, "PROFESSOR", post(path)
                .contentType(MediaType.APPLICATION_JSON).content(body))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU90-CA3 (H-05): un evento null en el lote de telemetría da 400 en events, no 500, y no guarda nada")
    void hu90Ca3TelemetryWithANullEventIsRejected() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        final String body = "{\"events\":[{\"seq\":1,\"type\":\"WINDOW_BLUR\","
                + "\"client_ts\":\"" + CLIENT_TS + "\",\"data\":{}},null]}";
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/telemetry")
                        .contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("events")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.attempt_telemetry_event WHERE attempt_id = ?",
                Integer.class, attemptId)).isZero();
    }

    @Test
    @DisplayName("HU113 CA2: catálogo inválido 400, más de 200 eventos 413 y el lote 31 429 con Retry-After")
    void telemetryRejectsInvalidOversizedAndExcessiveBatches() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        final String path = BASE + "/attempts/" + attemptId + "/telemetry";
        final String invalid = "{\"events\":[{\"seq\":1,\"type\":\"NOT_A_TYPE\","
                + "\"client_ts\":\"" + CLIENT_TS + "\",\"item_version_id\":" + versionId
                + ",\"data\":{}}]}";
        mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(invalid)))
                .andExpect(status().isBadRequest());

        final StringBuilder oversized = new StringBuilder("{\"events\":[");
        for (int index = 0; index <= 200; index++) {
            if (index > 0) {
                oversized.append(',');
            }
            oversized.append("{\"seq\":").append(index).append(",\"type\":\"WINDOW_BLUR\","
                    + "\"client_ts\":\"" + CLIENT_TS + "\",\"data\":{}}");
        }
        oversized.append("]}");
        mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(oversized.toString())))
                .andExpect(status().isPayloadTooLarge());

        final String oneEvent = "{\"events\":[{\"seq\":0,\"type\":\"WINDOW_BLUR\","
                + "\"client_ts\":\"" + CLIENT_TS + "\",\"data\":{}}]}";
        for (int batch = 0; batch < 30; batch++) {
            mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(oneEvent)))
                    .andExpect(status().isAccepted());
        }
        mvc.perform(asStudent(STUDENT, post(path).contentType(MediaType.APPLICATION_JSON).content(oneEvent)))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
    }

    @Test
    @DisplayName("HU65 CA1: el motor abre el intento; reintento igual 200, de otro alumno 409, sin contenido 404")
    void theEngineOpensTheAttempt() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.status").value("STARTED"));
        start(asEngine(), attemptId, challengeId).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.status").value("STARTED"));
        start(asEngine(), attemptId, challengeId, "8", null).andExpect(status().isConflict());
        start(asEngine(), UUID.randomUUID(), UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("P8: a service without organization receives organization-required and a malformed assertion gets 400")
    void aServiceAttemptRequiresAnOrganizationAssertion() throws Exception {
        final UUID attempt = UUID.randomUUID();
        start(asService(ENGINE), attempt, challengeId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-required"));
        start(asService(ENGINE).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(OrganizationGuard.ORGANIZATION_PARAM, "invalid"), UUID.randomUUID(), challengeId)
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU102 escenario 4 de G09: el reintento con el plazo que antes vino en null lo guarda y el status lo devuelve")
    void aRetryWithTheDeadlineThatCameNullOverwritesIt() throws Exception {
        final String path = BASE + "/attempts/" + attemptId + "/provisioning-status";
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asEngine(get(path))).andExpect(jsonPath("$.closes_at").doesNotExist());

        start(asEngine(), attemptId, challengeId, STUDENT, "2099-01-01T00:00:00.123456Z", "SUBMIT")
                .andExpect(status().isOk());
        mvc.perform(asEngine(get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.closes_at").value("2099-01-01T00:00:00.123456Z"));
        assertThat(onTimeLimitOf(attemptId)).isEqualTo("SUBMIT");
    }

    @Test
    @DisplayName("HU102: vale lo ultimo que manda el motor, tambien un plazo distinto o uno que vuelve a null")
    void aRetryKeepsTheLastValuesSent() throws Exception {
        final String path = BASE + "/attempts/" + attemptId + "/provisioning-status";
        start(asEngine(), attemptId, challengeId, STUDENT, "2099-01-01T00:00:00Z", "MARK_LATE")
                .andExpect(status().isCreated());
        start(asEngine(), attemptId, challengeId, STUDENT, "2099-02-01T00:00:00Z", "CLOSE")
                .andExpect(status().isOk());
        mvc.perform(asEngine(get(path))).andExpect(jsonPath("$.closes_at").value("2099-02-01T00:00:00Z"));
        assertThat(onTimeLimitOf(attemptId)).isEqualTo("CLOSE");

        start(asEngine(), attemptId, challengeId).andExpect(status().isOk());
        mvc.perform(asEngine(get(path))).andExpect(jsonPath("$.closes_at").doesNotExist());
        assertThat(onTimeLimitOf(attemptId)).isNull();
    }

    @Test
    @DisplayName("HU102: on_time_limit desconocido es 400; ausente queda en null")
    void anUnknownOnTimeLimitIsRejected() throws Exception {
        start(asEngine(), attemptId, challengeId, STUDENT, null, "LATER").andExpect(status().isBadRequest());
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        assertThat(onTimeLimitOf(attemptId)).isNull();
    }

    @Test
    @DisplayName("HU102: una apertura nueva con el plazo ya vencido sigue siendo 400")
    void aNewAttemptWithAPastDeadlineIsRejected() throws Exception {
        start(asEngine(), attemptId, challengeId, STUDENT, "2000-01-01T00:00:00Z", "SUBMIT")
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU65: el reintento con el mismo plazo confirma; despues del cierre es 409")
    void aRetryKeepsTheDeadlineAndAClosedAttemptConflicts() throws Exception {
        final String closesAt = "2099-01-01T00:00:00.123456789Z";
        start(asEngine(), attemptId, challengeId, STUDENT, closesAt).andExpect(status().isCreated());
        start(asEngine(), attemptId, challengeId, STUDENT, closesAt).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        start(asEngine(), attemptId, challengeId, STUDENT, closesAt).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HU65: el motor confirma la apertura con provisioning-status; 404 y 403")
    void theEngineConfirmsTheOpening() throws Exception {
        final String path = BASE + "/attempts/" + attemptId + "/provisioning-status";
        mvc.perform(asEngine(get(path))).andExpect(status().isNotFound());
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asEngine(get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.theoretical_challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.student_id").value(STUDENT))
                .andExpect(jsonPath("$.finalized").value(false));
        mvc.perform(asStudent(STUDENT, get(path))).andExpect(status().isForbidden());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        mvc.perform(asEngine(get(path))).andExpect(status().isOk()).andExpect(jsonPath("$.finalized").value(true));
    }

    @Test
    @DisplayName("HU65 CA1: sin rol MS, u otro servicio, 403")
    void onlyTheEngineOpensAttempts() throws Exception {
        final double before = metrics.counter("teoricos.access.denied", "reason", "caller").count();
        start(asStudent(STUDENT), attemptId, challengeId).andExpect(status().isForbidden());
        start(TestOrganizations.withPrimaryScope(asService("otro-service")), attemptId, challengeId)
                .andExpect(status().isForbidden());
        assertThat(metrics.counter("teoricos.access.denied", "reason", "caller").count()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("HU65: la vista del alumno por intento no trae la clave y es solo del dueno (CA2)")
    void onlyTheOwnerReadsTheAttempt() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());

        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].item_version_id").value(versionId))
                .andExpect(jsonPath("$.questions[0].criterion").doesNotExist());
        mvc.perform(asStudent("8", get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isForbidden());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + UUID.randomUUID() + "/student-view")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU65 CA2-CA5: guardar, entregar con nota y eventos en orden; la segunda entrega no repite")
    void theStudentSavesSubmitsAndSeesTheGrade() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent("8", draft())).andExpect(status().isForbidden());
        mvc.perform(asStudent(STUDENT, draft())).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.submitted").value(false))
                .andExpect(jsonPath("$.grade").doesNotExist());

        mvc.perform(asStudent("8", post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isForbidden());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.correction").value("IMMEDIATE"))
                .andExpect(jsonPath("$.grade").value(100.00));

        // CA4: ATTEMPT_FINALIZED antes que CHALLENGE_CORRECTED, los dos con clave attemptId.
        final List<OutboxEventEntity> events = eventsOf(attemptId);
        assertEquals(List.of("ATTEMPT_FINALIZED", "CHALLENGE_CORRECTED"),
                events.stream().map(OutboxEventEntity::getEventType).toList());

        // CA3: congelado. CA5: la segunda entrega devuelve lo mismo y no escribe eventos.
        mvc.perform(asStudent(STUDENT, draft())).andExpect(status().isConflict());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00));
        assertEquals(2, eventsOf(attemptId).size());
    }

    @Test
    @DisplayName("HU74 liberada por el Motor: submit y result traen el puntaje de cada pregunta")
    void withShowCorrectionOnSubmitAndResultCarryTheItems() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, draft())).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].points_obtained").value(100.00));
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    @DisplayName("HU74 NEVER: submit deja la nota pero no el puntaje de cada pregunta")
    void withShowCorrectionOffSubmitHidesTheItemsAndKeepsTheGrade() throws Exception {
        hideTheCorrection();
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, draft())).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00)).andExpect(jsonPath("$.items").isEmpty());
        // La segunda entrega devuelve lo mismo: tampoco filtra el detalle.
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.grade").value(100.00))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    @DisplayName("HU74 NEVER: result deja la nota pero no el puntaje de cada pregunta")
    void withShowCorrectionOffResultHidesTheItemsAndKeepsTheGrade() throws Exception {
        hideTheCorrection();
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, draft())).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("GRADED"))
                .andExpect(jsonPath("$.grade").value(100.00)).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    @DisplayName("HU68: lecturas de respaldo del motor, con y sin datos, 404 y 403")
    void theEngineHasBackupReads() throws Exception {
        mvc.perform(asEngine(get(BASE + "/challenges/" + challengeId + "/content-exists")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content_exists").value(true));
        mvc.perform(asEngine(get(BASE + "/challenges/" + UUID.randomUUID() + "/content-exists")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content_exists").value(false));
        mvc.perform(asStudent(STUDENT, get(BASE + "/challenges/" + challengeId + "/content-exists")))
                .andExpect(status().isForbidden());

        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/finalized"))).andExpect(status().isNotFound());
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/finalized")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.finalized").value(false))
                .andExpect(jsonPath("$.submission_datetime").doesNotExist())
                .andExpect(jsonPath("$.awaiting_manual_correction").value(false));
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/finalized")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.submission_datetime").exists())
                .andExpect(jsonPath("$.awaiting_manual_correction").value(false));
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/finalized")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU68: el motor lee la nota si se perdio CHALLENGE_CORRECTED; sin nota 404, otro 403")
    void theEngineReadsTheCorrection() throws Exception {
        final String path = BASE + "/attempts/" + attemptId + "/correction";
        mvc.perform(asEngine(get(path))).andExpect(status().isNotFound());
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asEngine(get(path))).andExpect(status().isNotFound());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, draft())).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        mvc.perform(asEngine(get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(100.00));
        mvc.perform(asStudent(STUDENT, get(path))).andExpect(status().isForbidden());
        mvc.perform(asService("otro-service", get(path))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU68: sin respuestas la nota es 0 y el motor la lee igual")
    void anEmptySubmissionReportsAZeroGrade() throws Exception {
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/correction"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(0));
    }

    @Test
    @DisplayName("HU68: un intento diferido entregado sigue en 404 y avisa que espera a un profesor")
    void aDeferredAttemptHasNoCorrectionYet() throws Exception {
        // El modo se decide por intento: el intento diferido es el que recibio una abierta, no solo el que
        // tiene el contenido marcado DEFERRED.
        jdbc.update("UPDATE teoricos.contents SET correction = 'DEFERRED' WHERE challenge_id = ?", challengeId);
        jdbc.update("UPDATE teoricos.item_versions SET type = 'OPEN_ANSWER', payload = ?, criterion = '{}' WHERE id = ?",
                "{\"instructions\":\"Explica\"}", versionId);
        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, put(BASE + "/attempts/" + attemptId + "/draft")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"answers": [{"item_version_id": %s, "response": {"answer": "Un texto"}}]}
                        """.formatted(versionId))))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        // El motor ve que la entrega espera a un profesor y no la vence como una correccion automatica colgada.
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/finalized")))
                .andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.awaiting_manual_correction").value(true));
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/correction"))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Issue #189: /finalized separa el intento inexistente (404 THEORY_ATTEMPT_NOT_FOUND) del no entregado (200)")
    void issue189FinalizedTellsAMissingAttemptFromOneNotSubmitted() throws Exception {
        final String path = BASE + "/attempts/" + attemptId + "/finalized";
        mvc.perform(asEngine(get(path))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("no existe el intento"));

        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asEngine(get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(false))
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    @DisplayName("Issue #189: /correction separa el intento inexistente (THEORY_ATTEMPT_NOT_FOUND) del que no tiene nota (NOT_FOUND)")
    void issue189CorrectionTellsAMissingAttemptFromOneWithoutGrade() throws Exception {
        final String path = BASE + "/attempts/" + attemptId + "/correction";
        mvc.perform(asEngine(get(path))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("no existe el intento"));

        start(asEngine(), attemptId, challengeId).andExpect(status().isCreated());
        mvc.perform(asEngine(get(path))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("el intento no tiene nota"));
    }

    @Test
    @DisplayName("Issue #189: student-view, result y provisioning-status de un intento inexistente dan THEORY_ATTEMPT_NOT_FOUND")
    void issue189TheOtherAttemptReadsNameTheMissingAttempt() throws Exception {
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_NOT_FOUND"));
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_NOT_FOUND"));
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/provisioning-status")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_NOT_FOUND"));
    }

    @Test
    @DisplayName("HU65: provisioning-status devuelve el plazo como quedo guardado, en microsegundos")
    void theConfirmationReturnsTheStoredDeadline() throws Exception {
        start(asEngine(), attemptId, challengeId, STUDENT, "2099-01-01T00:00:00.123456789Z")
                .andExpect(status().isCreated());
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/provisioning-status")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closes_at").value("2099-01-01T00:00:00.123456Z"));
    }

    private ResultActions start(final MockHttpServletRequestBuilder caller, final UUID attempt, final UUID challenge)
            throws Exception {
        return start(caller, attempt, challenge, STUDENT, null);
    }

    private ResultActions start(final MockHttpServletRequestBuilder caller, final UUID attempt, final UUID challenge,
                                final String student, final String closesAt) throws Exception {
        return start(caller, attempt, challenge, student, closesAt, null);
    }

    private ResultActions start(final MockHttpServletRequestBuilder caller, final UUID attempt, final UUID challenge,
                                final String student, final String closesAt, final String onTimeLimit) throws Exception {
        final String deadline = closesAt == null ? "null" : "\"" + closesAt + "\"";
        final String action = onTimeLimit == null ? "null" : "\"" + onTimeLimit + "\"";
        return mvc.perform(caller.contentType(MediaType.APPLICATION_JSON).content("""
                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72, "closes_at": %s,
                 "on_time_limit": %s}
                """.formatted(attempt, challenge, student, deadline, action)));
    }

    private String onTimeLimitOf(final UUID attempt) {
        return jdbc.queryForObject("SELECT on_time_limit FROM teoricos.draft_attempt WHERE delivery_id = ?",
                String.class, attempt);
    }

    private MockHttpServletRequestBuilder draft() {
        return put(BASE + "/attempts/" + attemptId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"answers": [{"item_version_id": %s, "response": {"value": true}}]}
                """.formatted(versionId));
    }

    private List<OutboxEventEntity> eventsOf(final UUID attempt) {
        return outbox.findAll().stream().filter(event -> attempt.toString().equals(event.getKafkaKey()))
                .sorted(Comparator.comparing(OutboxEventEntity::getCreatedAt)).toList();
    }

    private MockHttpServletRequestBuilder asEngine() {
        return TestOrganizations.withPrimaryScope(TestOrganizations.withCorrectionRequestScope(asService(ENGINE)));
    }

    private static MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(TestOrganizations.withCorrectionRequestScope(asService(ENGINE, request)));
    }

    private MockHttpServletRequestBuilder asService(final String serviceId) {
        return asService(serviceId, post(BASE + "/attempts"));
    }

    private static MockHttpServletRequestBuilder asService(final String serviceId,
                                                           final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, serviceId)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST);
    }

    private MockHttpServletRequestBuilder asStudent(final String id) {
        return asStudent(id, post(BASE + "/attempts"));
    }

    private static MockHttpServletRequestBuilder asStudent(final String id, final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, id).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private static MockHttpServletRequestBuilder asStudentRole(final String id, final String role,
                                                               final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, id).header(IdentityHeaders.USER_ROLES, role);
    }
}

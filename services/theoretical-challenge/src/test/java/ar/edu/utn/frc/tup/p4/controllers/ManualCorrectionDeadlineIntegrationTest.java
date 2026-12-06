package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.events.AttemptExpiredHandler;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.CorrectionExpirationScheduler;
import ar.edu.utn.frc.tup.p4.services.CorrectionExpirationSweep;
import ar.edu.utn.frc.tup.p4.services.ManualGradingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU82 de punta a punta sobre H2: la correccion manual vence a la vez que el intento en el
 * motor. Un cuestionario diferido con una pregunta de verdadero o falso y una abierta queda
 * {@code PENDING} al entregarse; el reloj lo mueve el test.
 */
@SpringBootTest
@Transactional
class ManualCorrectionDeadlineIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String TEACHER = "1ec73526-e3d4-5f93-b5a0-f817d1a6bfc1";
    private static final String STUDENT = "4acfe82d-0d01-5749-b172-1d86384fe7ee";
    private static final BigDecimal HALF = new BigDecimal("50.00");
    private static final String CHALLENGE_CORRECTED = "CHALLENGE_CORRECTED";

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private MovableClock clock;
    @Autowired private CorrectionExpirationSweep sweep;
    @Autowired private AttemptExpiredHandler handler;
    @Autowired private ManualGradingService manualGrading;

    @Value("${app.correction.dispatcher-service-id}")
    private String engine;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private UUID challengeId;
    private UUID attemptId;
    private Long closedVersionId;
    private Long openVersionId;

    /** Reloj que el test mueve a mano, en microsegundos como el de produccion y la base. */
    static final class MovableClock extends Clock {
        private Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        void set(final Instant instant) {
            now = instant.truncatedTo(ChronoUnit.MICROS);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }

    @BeforeEach
    void aDeferredChallenge() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        clock.set(Instant.parse("2026-10-09T18:00:00Z"));
        attemptId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        final Instant now = clock.instant();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, now);
        content.setChallengeId(challengeId);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        final ItemEntity closed = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        closed.addVersion("HTTP usa el puerto 80", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity open = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        open.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}", now);
        final ItemVersionEntity closedVersion = items.saveAndFlush(closed).getLatestVersion();
        final ItemVersionEntity openVersion = items.saveAndFlush(open).getLatestVersion();
        closedVersionId = closedVersion.getId();
        openVersionId = openVersion.getId();
        content.addItem(closedVersion, 1, HALF);
        content.addItem(openVersion, 2, HALF);
        contents.saveAndFlush(content);
    }

    // ------------------------------------------------------------ apertura (#7975)

    @Test
    @DisplayName("HU82 #7975: el plazo que manda el motor al abrir queda guardado con el intento")
    void theEngineDeadlineIsKeptWithTheAttempt() throws Exception {
        open(48).andExpect(status().isCreated());

        assertThat(draft().getCorrectionDeadlineHours()).isEqualTo(48);
    }

    @Test
    @DisplayName("HU82 #7975: sin plazo de Engine la apertura se rechaza")
    void withoutAnEngineDeadlineTheAttemptIsRejected() throws Exception {
        open(null).andExpect(status().isBadRequest());

        assertThat(drafts.findByDeliveryId(attemptId)).isEmpty();
    }

    /**
     * @param hours un plazo fuera de 1 a 720 horas
     */
    @ParameterizedTest(name = "correction_deadline_hours {0}")
    @ValueSource(ints = {0, -1, 721})
    @DisplayName("HU82 #7975: un plazo fuera de 1 a 720 horas da 400 y el intento no se abre")
    void aDeadlineOutOfRangeIsRejected(final int hours) throws Exception {
        open(hours).andExpect(status().isBadRequest());

        assertThat(drafts.findByDeliveryId(attemptId)).isEmpty();
    }

    @Test
    @DisplayName("HU82 #7975 y HU102: el reintento confirma el intento y se queda con el ultimo plazo que mando el motor")
    void aRetryKeepsTheLastDeadline() throws Exception {
        open(48).andExpect(status().isCreated());

        open(48).andExpect(status().isOk());
        assertThat(draft().getCorrectionDeadlineHours()).isEqualTo(48);
        open(24).andExpect(status().isOk());
        assertThat(draft().getCorrectionDeadlineHours()).isEqualTo(24);
        open(null).andExpect(status().isBadRequest());
        assertThat(draft().getCorrectionDeadlineHours()).isEqualTo(24);
    }

    // ------------------------------------------------------- vencimiento (#7976)

    @Test
    @DisplayName("HU82 CA1 #7976: con plazo del motor, la entrega PENDING vence a esas horas menos el margen")
    void ca1TheDueDateUsesTheEngineDeadline() throws Exception {
        open(48).andExpect(status().isCreated());

        submit();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluation().getCorrectionDueAt()).isEqualTo(Instant.parse("2026-10-11T17:00:00Z"));
    }

    @Test
    @DisplayName("HU82 CA1 #7976: un intento abierto antes de que Engine mandara el plazo vence con las 72 h de entonces")
    void ca1ALegacyAttemptWithoutStoredHoursDueWithTheLegacyWindow() throws Exception {
        open(48).andExpect(status().isCreated());
        final DraftAttemptEntity legacy = drafts.findByDeliveryId(attemptId).orElseThrow();
        legacy.setCorrectionDeadlineHours(null);
        drafts.saveAndFlush(legacy);

        submit();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluation().getCorrectionDueAt()).isEqualTo(Instant.parse("2026-10-12T17:00:00Z"));
    }

    @Test
    @DisplayName("HU82 CA1 #7976: sin plazo de Engine no se abre un intento sin fuente de vencimiento")
    void ca1TheDueDateRequiresTheEngineDeadline() throws Exception {
        open(null).andExpect(status().isBadRequest());
        assertThat(drafts.findByDeliveryId(attemptId)).isEmpty();
    }

    @Test
    @DisplayName("HU82 CA1 #7976: una entrega que no espera al profesor no tiene vencimiento")
    void ca1ADeliveryWithoutManualCorrectionHasNoDueDate() throws Exception {
        open(48).andExpect(status().isCreated());

        submitWith("[]");

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.NO_ANSWERS);
        assertThat(evaluation().getCorrectionDueAt()).isNull();
    }

    // ------------------------------------------------------ 409 por plazo (#7977)

    @Test
    @DisplayName("HU82 CA2 escenario 1 #7977: dentro del plazo el profesor corrige y la nota sale al motor")
    void ca2WithinTheDeadlineTheTeacherGrades() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        final String correction = pendingCorrectionId();
        // HU96: el ultimo instante del profesor es finalize_at (10 min antes del vencimiento de la HU82).
        clock.set(evaluation().getFinalizeAt().minusSeconds(1));

        settle(correction).andExpect(status().isOk());

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(eventTypes()).contains(CHALLENGE_CORRECTED);
    }

    @Test
    @DisplayName("HU82 CA2 escenario 2 #7977: vencido el plazo, 409 sin puntaje ni evento de nota")
    void ca2AfterTheDeadlineTheGradeIsRejected() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        final String correction = pendingCorrectionId();
        clock.set(Instant.parse("2026-10-11T17:00:00Z"));

        settle(correction).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_CORRECTION_DEADLINE_PASSED"))
                .andExpect(jsonPath("$.message").value(ManualGradingService.CORRECTION_EXPIRED));

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(details.findByEvaluationId(evaluation().getId()))
                .anySatisfy(item -> assertThat(item.getPointsObtained()).isNull());
        assertThat(eventTypes()).doesNotContain(CHALLENGE_CORRECTED);
    }

    @Test
    @DisplayName("HU82 CA2 #7977: una correccion ya vencida (EXPIRED) tambien da 409")
    void ca2AnExpiredEvaluationRejectsGrades() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        final String correction = pendingCorrectionId();
        final EvaluationEntity expired = evaluation();
        expired.setStatus(EvaluationStatus.EXPIRED);
        evaluations.saveAndFlush(expired);

        settle(correction).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_CORRECTION_DEADLINE_PASSED"))
                .andExpect(jsonPath("$.message").value(ManualGradingService.CORRECTION_EXPIRED));
    }

    @Test
    @DisplayName("HU82 CA2 / HU34 #7977: vencido el plazo, tampoco se modifica un puntaje ya asentado de la entrega")
    void ca2AnExpiredDeliveryRejectsModifyingASettledScore() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        final EvaluationEntity delivered = evaluation();
        final Long graded = details.findByEvaluationId(delivered.getId()).stream()
                .filter(item -> item.getPointsObtained() != null)
                .findFirst().orElseThrow().getContentItemId();
        clock.set(Instant.parse("2026-10-11T17:00:00Z"));

        assertThatThrownBy(() -> manualGrading.updateScore(delivered.getId(), graded, new BigDecimal("10.00"),
                "Reviso la consigna con el curso", "professor-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo(ManualGradingService.CORRECTION_EXPIRED);
                });
        assertThat(details.findByEvaluationId(delivered.getId())).anySatisfy(
                item -> assertThat(item.getPointsObtained()).isEqualByComparingTo("50.00"));
    }

    // ------------------------------------------------------------- barrido (#7978)

    @Test
    @DisplayName("HU82 CA3 escenario 3 #7978: el barrido deja PENDING lo que todavia esta en plazo")
    void ca3TheSweepLeavesWhatIsStillOnTime() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        clock.set(Instant.parse("2026-10-11T16:59:59Z"));

        sweep.expireDue();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @Test
    @DisplayName("HU82 CA3 escenario 3 #7978: el barrido vence lo olvidado, sin nota ni evento, y repetirlo no cambia nada")
    void ca3TheSweepExpiresWhatWasForgotten() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        clock.set(Instant.parse("2026-10-11T17:00:00Z"));

        sweep.expireDue();
        final List<String> eventsAfterTheFirstSweep = eventTypes();
        sweep.expireDue();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
        assertThat(evaluation().getGrade()).isNull();
        assertThat(eventTypes()).isEqualTo(eventsAfterTheFirstSweep).doesNotContain(CHALLENGE_CORRECTED);
    }

    @Test
    @DisplayName("HU82 #7978: el barrido programado no existe salvo que se encienda; en los tests esta apagado")
    void theScheduledSweepIsOffInTests() {
        assertThat(context.getBeansOfType(CorrectionExpirationScheduler.class)).isEmpty();
    }

    // ------------------------------------------------------- cola del profesor (#7979)

    @Test
    @DisplayName("HU82 CA4 #7979: en plazo la respuesta esta en la cola, sin instante propio, y avisa cuando vence pronto")
    void ca4ThePendingQueueWarnsWhenACorrectionIsDueSoon() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();

        mvc.perform(asTeacher(get(BASE + "/corrections/pending")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].due_soon").value(false))
                .andExpect(jsonPath("$[0].correction_due_at").doesNotExist());

        clock.set(Instant.parse("2026-10-11T05:00:01Z"));
        mvc.perform(asTeacher(get(BASE + "/corrections/pending")))
                .andExpect(jsonPath("$[0].due_soon").value(true));
    }

    @Test
    @DisplayName("HU82 CA4 #7979: el conteo por contenido trae el vencimiento mas proximo")
    void ca4TheCountByContentCarriesTheNextDueDate() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();

        mvc.perform(asTeacher(get(BASE + "/corrections/pending/count")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].pending").value(1))
                .andExpect(jsonPath("$[0].next_due_at").value("2026-10-11T17:00:00Z"));
    }

    @Test
    @DisplayName("HU82 CA4 #7979: vencido el plazo, la respuesta sale de la cola y del conteo aunque no haya pasado el barrido")
    void ca4AnOverdueCorrectionLeavesTheQueueBeforeTheSweep() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        clock.set(Instant.parse("2026-10-11T17:00:00Z"));

        mvc.perform(asTeacher(get(BASE + "/corrections/pending"))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(asTeacher(get(BASE + "/corrections/pending/count"))).andExpect(jsonPath("$.length()").value(0));
    }

    // ---------------------------------------- lo que ven el alumno y el motor (#7980)

    @Test
    @DisplayName("HU82 CA5 escenario 2 #7980: vencida la correccion, el alumno ve CORRECTION_EXPIRED sin nota")
    void ca5TheStudentSeesTheExpiredCorrection() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        clock.set(Instant.parse("2026-10-11T17:00:00Z"));
        sweep.expireDue();

        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CORRECTION_EXPIRED"))
                .andExpect(jsonPath("$.grade").isEmpty())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    @DisplayName("HU82 CA9 #7980: el motor recibe 404 al consultar la nota de una correccion vencida")
    void ca9TheEngineGetsNotFoundForAnExpiredCorrection() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        clock.set(Instant.parse("2026-10-11T17:00:00Z"));
        sweep.expireDue();

        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/correction")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU82 CA9 escenario 7 #7980: corregida en plazo, el motor la consulta antes de vencer y recibe la nota")
    void ca9TheEngineGetsTheGradeCorrectedOnTime() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        settle(pendingCorrectionId()).andExpect(status().isOk());
        clock.set(Instant.parse("2026-10-11T18:00:00Z"));

        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/correction")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(75.00));
    }

    // ------------------------------------------- aviso del motor por Kafka (#7981)

    @Test
    @DisplayName("HU82 CA6 escenario 4 #7981: si el motor vence antes, la correccion vence en ese momento")
    void ca6TheEngineExpiresBeforeUs() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        final String correction = pendingCorrectionId();

        assertThat(handler.handle(aborted(UUID.randomUUID(), "THEORETICAL", "EXPIRED"))).isTrue();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.EXPIRED);
        assertThat(evaluation().getEngineExpiredAt()).isEqualTo(clock.instant());
        settle(correction).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HU82 CA6 escenario 5 #7981: una nota que llego tarde al motor no se borra, pero el alumno la ve vencida")
    void ca6AGradeTheEngineDidNotTakeIsKeptAndShownAsExpired() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        settle(pendingCorrectionId()).andExpect(status().isOk());

        assertThat(handler.handle(aborted(UUID.randomUUID(), "THEORETICAL", "EXPIRED"))).isTrue();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.FINAL);
        assertThat(evaluation().getGrade()).isEqualByComparingTo("75.00");
        assertThat(evaluation().getEngineExpiredAt()).isNotNull();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("CORRECTION_EXPIRED"))
                .andExpect(jsonPath("$.grade").isEmpty());
    }

    @Test
    @DisplayName("HU82 CA6 escenario 6 #7981: el mismo eventId dos veces cambia el estado una sola vez")
    void ca6ARepeatedEventChangesNothing() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();
        final UUID eventId = UUID.randomUUID();
        assertThat(handler.handle(aborted(eventId, "THEORETICAL", "EXPIRED"))).isTrue();
        final Instant firstNotice = evaluation().getEngineExpiredAt();
        clock.set(clock.instant().plusSeconds(60));

        assertThat(handler.handle(aborted(eventId, "THEORETICAL", "EXPIRED"))).isFalse();

        assertThat(evaluation().getEngineExpiredAt()).isEqualTo(firstNotice);
    }

    @Test
    @DisplayName("HU82 CA6 #7981 / #84: un sobre en camelCase no modifica la correccion")
    void ca6ACamelCaseEnvelopeIsIgnored() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();

        assertThat(handler.handle("""
                {"eventId": "%s", "eventType": "CHALLENGE_ABORTED", "eventVersion": 1,
                 "producer": "tema-03-challenges-service",
                 "payload": {"attemptId": "%s", "contentType": "THEORETICAL",
                             "result": {"status": null, "closureReason": "EXPIRED"}}}
                """.formatted(UUID.randomUUID(), attemptId))).isFalse();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.PENDING);
    }

    @Test
    @DisplayName("HU82 CA6 #7981: otro motivo, otro tipo de contenido, otra version o un intento ajeno no tocan nada")
    void ca6OtherClosuresAreDiscarded() throws Exception {
        open(48).andExpect(status().isCreated());
        submit();

        assertThat(handler.handle(aborted(UUID.randomUUID(), "THEORETICAL", "CANCELLED"))).isFalse();
        assertThat(handler.handle(aborted(UUID.randomUUID(), "PRACTICAL", "EXPIRED"))).isFalse();
        assertThat(handler.handle(aborted(UUID.randomUUID(), "THEORETICAL", "EXPIRED")
                .replace("\"event_version\": 1", "\"event_version\": 2"))).isFalse();
        assertThat(handler.handle(aborted(UUID.randomUUID(), "THEORETICAL", "EXPIRED")
                .replace(attemptId.toString(), UUID.randomUUID().toString()))).isFalse();

        assertThat(evaluation().getStatus()).isEqualTo(EvaluationStatus.PENDING);
        assertThat(evaluation().getEngineExpiredAt()).isNull();
    }

    // ---------------------------------------------------------------- apoyo

    /** El CHALLENGE_ABORTED del contrato Kafka v8: sobre y payload en snake_case. */
    private String aborted(final UUID eventId, final String contentType, final String reason) {
        return """
                {"event_id": "%s", "event_type": "CHALLENGE_ABORTED", "event_version": 1,
                 "producer": "tema-03-challenges-service", "organization_id": "%s",
                 "payload": {"id_attempt": "%s", "challenge_type": "NORMAL", "content_type": "%s",
                             "result": {"status": null, "score": null, "closure_reason": "%s"}}}
                """.formatted(eventId, TestOrganizations.PRIMARY_HEADER, attemptId, contentType, reason);
    }

    private MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                IdentityHeaders.PRINCIPAL_TYPE_SERVICE).header(IdentityHeaders.SERVICE_ID, engine)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST));
    }

    private String pendingCorrectionId() throws Exception {
        final String body = mvc.perform(asTeacher(get(BASE + "/corrections/pending")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(body).get(0).path("correction_id").asString();
    }

    private ResultActions settle(final String correction) throws Exception {
        return mvc.perform(asTeacher(post(BASE + "/corrections/" + correction))
                .contentType(MediaType.APPLICATION_JSON).content("{\"points\": 25.00}"));
    }

    private List<String> eventTypes() {
        return outbox.findAll().stream()
                .filter(event -> attemptId.toString().equals(event.getKafkaKey()))
                .map(OutboxEventEntity::getEventType).toList();
    }

    private static MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    /** El alumno responde bien la de verdadero o falso y algo en la abierta, y entrega. */
    private void submit() throws Exception {
        submitWith("[{\"item_version_id\":" + closedVersionId + ",\"response\":{\"value\":true}},"
                + "{\"item_version_id\":" + openVersionId + ",\"response\":{\"answer\":\"Un numero de servicio\"}}]");
    }

    private void submitWith(final String answers) throws Exception {
        final DraftAttemptEntity draft = draft();
        draft.saveAnswers(answers, clock.instant());
        drafts.saveAndFlush(draft);
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
    }

    private EvaluationEntity evaluation() {
        return evaluations.findByDeliveryId(attemptId).orElseThrow();
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private ResultActions open(final Integer hours) throws Exception {
        final String deadline = hours == null ? "" : ", \"correction_deadline_hours\": " + hours;
        return mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.SERVICE_ID, engine)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s"%s}
                        """.formatted(attemptId, challengeId, STUDENT, deadline)));
    }

    private DraftAttemptEntity draft() {
        return drafts.findByDeliveryId(attemptId).orElseThrow();
    }
}

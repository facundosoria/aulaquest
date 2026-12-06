package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.events.AttemptExpiredHandler;
import com.jayway.jsonpath.JsonPath;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.TimeLimitSubmitSweep;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Review del PR #27, punto 3: el plazo {@code closesAt} que manda el motor al abrir el
 * intento. Despues del plazo el borrador no se guarda (H-23), la vista sigue siendo de
 * lectura y la entrega congela lo guardado antes, igual que el vencimiento de HU66.
 */
@SpringBootTest
class AttemptDeadlineIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final Duration WINDOW = Duration.ofMinutes(10);
    /** HU102 e2e: el time_limit_minutes del desafio en el motor. */
    private static final Duration TIME_LIMIT = Duration.ofMinutes(30);

    @Autowired private WebApplicationContext context;
    @Autowired private AttemptExpiredHandler expired;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MovableClock clock;
    @Autowired private TimeLimitSubmitSweep sweep;

    private MockMvc mvc;
    private UUID challengeId;
    private UUID attemptId;
    private Long versionId;
    private Long itemId;

    /**
     * Reloj que el test mueve a mano, sin esperas ni fechas "un poco en el pasado".
     * En microsegundos, como el de produccion y como la base.
     */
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
    void aChallengeWithOneTrueFalseQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        clock.set(Instant.now());
        final String teacher = UUID.randomUUID().toString();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, clock.instant());
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", clock.instant());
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

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptId);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)",
                attemptId.toString(), challengeId.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challengeId);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challengeId);
        ComposedCopies.deleteCopiesOf(jdbc, itemId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
    }

    @Test
    @DisplayName("Con closesAt: antes guarda; despues 409 al guardar, la vista sigue y la entrega congela lo guardado")
    void afterTheDeadlineTheDraftFreezesAndTheSubmitGradesWhatWasSaved() throws Exception {
        final Instant opened = clock.instant();
        start(opened.plus(WINDOW)).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(opened.plus(WINDOW));

        mvc.perform(asStudent(draft(false))).andExpect(status().isConflict());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
    }

    @Test
    @DisplayName("Un closesAt que ya paso se rechaza con 400 y el intento no se abre")
    void aDeadlineThatAlreadyPassedIsRejected() throws Exception {
        start(clock.instant()).andExpect(status().isBadRequest());
        start(clock.instant().minus(WINDOW)).andExpect(status().isBadRequest());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Sin closesAt el borrador sigue guardando como antes")
    void withoutADeadlineTheDraftKeepsSaving() throws Exception {
        start(null).andExpect(status().isCreated());
        clock.set(clock.instant().plus(Duration.ofDays(30)));
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "on_time_limit {0}")
    @ValueSource(strings = {"SUBMIT", "CLOSE"})
    @DisplayName("HU102: con SUBMIT o CLOSE, despues del plazo la entrega del alumno es 409 con codigo y no se cierra nada")
    void afterTheDeadlineTheStudentCannotSubmitWithSubmitOrClose(final String onTimeLimit) throws Exception {
        final Instant opened = clock.instant();
        start(opened.plus(WINDOW), onTimeLimit).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(opened.plus(WINDOW));

        mvc.perform(asStudent(draft(false))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_DEADLINE_PASSED"));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_DEADLINE_PASSED"));
        // La vista sigue en solo lectura (D2) y el intento sigue sin entregar: lo cierra el motor.
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("DEADLINE_PASSED"));
        assertThat(evaluations()).isZero();
        assertThat(finalizedEvents()).isZero();
    }

    @Test
    @DisplayName("HU102: con MARK_LATE, despues del plazo el alumno entrega tarde con su hora real y sale ATTEMPT_FINALIZED")
    void withMarkLateTheStudentSubmitsLate() throws Exception {
        final Instant opened = clock.instant();
        start(opened.plus(WINDOW), "MARK_LATE").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        final Instant late = opened.plus(WINDOW).plus(Duration.ofMinutes(3));
        clock.set(late);

        mvc.perform(asStudent(draft(false))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_DEADLINE_PASSED"));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
        assertThat(finalizedEvents()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT closed_at FROM teoricos.evaluation WHERE delivery_id = ?",
                Instant.class, attemptId)).isEqualTo(late);
    }

    @ParameterizedTest(name = "on_time_limit {0}")
    @ValueSource(strings = {"SUBMIT", "MARK_LATE", "CLOSE"})
    @DisplayName("HU102: antes del plazo el alumno entrega como siempre, sea cual sea on_time_limit")
    void beforeTheDeadlineEveryActionSubmits(final String onTimeLimit) throws Exception {
        start(clock.instant().plus(WINDOW), onTimeLimit).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());
        clock.set(clock.instant().plus(WINDOW).minus(Duration.ofSeconds(1)));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true));
    }

    @Test
    @DisplayName("HU102: una entrega repetida despues del plazo devuelve la entrega ya hecha, sin 409")
    void aRepeatedSubmitAfterTheDeadlineReturnsTheExistingOne() throws Exception {
        final Instant opened = clock.instant();
        start(opened.plus(WINDOW), "SUBMIT").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());

        clock.set(opened.plus(WINDOW).plus(Duration.ofMinutes(1)));

        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true));
    }

    @Test
    @DisplayName("HU102 CA1 y CA3: student-view trae el plazo del motor y la hora del servicio para el timer")
    void theStudentViewCarriesTheDeadlineAndTheServerTime() throws Exception {
        final Instant closesAt = clock.instant().plus(WINDOW);
        start(closesAt, "SUBMIT").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.closes_at").value(closesAt.toString()))
                .andExpect(jsonPath("$.server_time").value(clock.instant().toString()))
                .andExpect(jsonPath("$.on_time_limit").value("SUBMIT"));
    }

    @Test
    @DisplayName("HU102 CA4: sin plazo, student-view trae closes_at en null y el timer no se muestra")
    void withoutADeadlineTheStudentViewHasNoClosesAt() throws Exception {
        start(null).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.closes_at").doesNotExist())
                .andExpect(jsonPath("$.server_time").value(clock.instant().toString()));
    }

    // ------------------------------------------- e2e con el motor simulado (timer de HU102)

    @Test
    @DisplayName("HU102 e2e: el motor enciende su flag, reabre con el plazo real y el timer llega a cero entregando")
    void e2eTheEngineSendsTheRealDeadlineAndTheTimerSubmitsAtZero() throws Exception {
        final Instant opened = clock.instant();
        // 1. Motor de hoy, con el flag apagado: abre sin closes_at y el alumno no ve timer (CA4).
        start(null).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.closes_at").doesNotExist());

        // 2. Flag encendido: el motor reintenta la apertura con su plazo efectivo, inicio + time_limit_minutes
        //    (30), como Instant con nanosegundos. Vale el ultimo plazo y su verificacion compara por valor.
        final Instant engineDeadline = opened.plus(TIME_LIMIT).plusNanos(123_456_789);
        start(engineDeadline).andExpect(status().isOk());
        final String provisioning = mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId
                        + "/provisioning-status")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final Instant stored = Instant.parse(JsonPath.read(provisioning, "$.closes_at"));
        assertThat(stored).isEqualTo(engineDeadline.truncatedTo(ChronoUnit.MICROS));

        // 3. El alumno recarga: el timer arranca en el tiempo configurado, contado con la hora del servicio (CA1, CA3).
        clock.set(opened.plus(Duration.ofSeconds(5)));
        final String view = mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final Instant closesAt = Instant.parse(JsonPath.read(view, "$.closes_at"));
        final Instant serverTime = Instant.parse(JsonPath.read(view, "$.server_time"));
        assertThat(Duration.between(serverTime, closesAt))
                .isEqualTo(TIME_LIMIT.minusSeconds(5).plusNanos(123_456_000));
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        // 4. El timer llega a cero (CA2): el ultimo autoguardado del front llega tarde y es 409 con codigo,
        //    el front entrega igual y vale lo guardado antes del plazo.
        clock.set(closesAt);
        mvc.perform(asStudent(draft(false))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_DEADLINE_PASSED"));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
        assertThat(finalizedEvents()).isEqualTo(1);

        // 5. ATTEMPT_EXPIRED llega 30 s despues: el intento ya estaba entregado y no cambia nada.
        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(attemptExpired())).isFalse();
        assertThat(evaluations()).isEqualTo(1);
        assertThat(finalizedEvents()).isEqualTo(1);
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
    }

    @Test
    @DisplayName("HU102 e2e: si el alumno cerro la pestana, ATTEMPT_EXPIRED cierra el intento con lo guardado")
    void e2eTheExpiredEventClosesAnAttemptTheStudentLeft() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(1));
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("DEADLINE_PASSED"));

        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(attemptExpired())).isTrue();
        assertThat(evaluations()).isEqualTo(1);
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
    }

    // ------------------------------------- HU102 pt2: ATTEMPT_EXPIRED segun on_time_limit

    @Test
    @DisplayName("HU102 pt2: con SUBMIT de la apertura, ATTEMPT_EXPIRED entrega lo guardado a la hora del plazo, "
            + "publica la nota y no ATTEMPT_FINALIZED")
    void submitFromTheOpeningClosesAtTheDeadlineWithoutFinalized() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "SUBMIT").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(attemptExpired(null, closesAt))).isTrue();

        assertThat(jdbc.queryForObject("SELECT closed_at FROM teoricos.evaluation WHERE delivery_id = ?",
                Instant.class, attemptId)).isEqualTo(closesAt);
        assertThat(finalizedEvents()).isZero();
        assertThat(correctedEvents()).isEqualTo(1);
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
    }

    @Test
    @DisplayName("HU102 pt2: el on_time_limit del evento manda sobre el de la apertura y sin respuestas la nota es 0")
    void submitFromTheEventGradesAnEmptyAttemptWithZero() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(attemptExpired("SUBMIT", closesAt.plusNanos(789)))).isTrue();

        assertThat(jdbc.queryForObject("SELECT closed_at FROM teoricos.evaluation WHERE delivery_id = ?",
                Instant.class, attemptId)).isEqualTo(closesAt);
        assertThat(finalizedEvents()).isZero();
        assertThat(correctedEvents()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attemptId)).isEqualByComparingTo("0");
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.submitted").value(true));
    }

    @Test
    @DisplayName("HU102 pt2: con MARK_LATE, ATTEMPT_EXPIRED no cierra y el alumno todavia entrega tarde")
    void markLateLeavesTheAttemptOpen() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "MARK_LATE").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(attemptExpired("MARK_LATE", closesAt))).isFalse();
        assertThat(evaluations()).isZero();

        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true));
        assertThat(finalizedEvents()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU102 pt2: con CLOSE, ATTEMPT_EXPIRED no entrega: el cierre llega con CHALLENGE_ABORTED")
    void closeDoesNotSubmit() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "CLOSE").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(attemptExpired(null, closesAt))).isFalse();

        assertThat(evaluations()).isZero();
        assertThat(finalizedEvents()).isZero();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("DEADLINE_PASSED"));
    }

    // ------------------------------------------ HU102 pt2: respaldo sin ATTEMPT_EXPIRED

    @Test
    @DisplayName("HU102 pt2: si ATTEMPT_EXPIRED no llega, el barrido cierra el SUBMIT vencido a la hora del plazo, "
            + "sin ATTEMPT_FINALIZED, y el evento tardio no cambia nada")
    void theSweepClosesASubmitAttemptWithoutTheEvent() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "SUBMIT").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(closesAt.plus(Duration.ofMinutes(2)));
        sweep.closeOverdue();

        assertThat(jdbc.queryForObject("SELECT closed_at FROM teoricos.evaluation WHERE delivery_id = ?",
                Instant.class, attemptId)).isEqualTo(closesAt);
        assertThat(finalizedEvents()).isZero();
        assertThat(correctedEvents()).isEqualTo(1);
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));

        assertThat(expired.handle(attemptExpired("SUBMIT", closesAt))).isFalse();
        assertThat(evaluations()).isEqualTo(1);
        assertThat(correctedEvents()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU102 pt2: el barrido espera al evento del motor: dentro de la espera no cierra")
    void theSweepWaitsForTheEngineEvent() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "SUBMIT").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(30));
        sweep.closeOverdue();

        assertThat(evaluations()).isZero();
    }

    @Test
    @DisplayName("HU102 pt2: el barrido no toca MARK_LATE, CLOSE ni los intentos sin on_time_limit")
    void theSweepOnlyClosesSubmit() throws Exception {
        for (final String action : new String[] {"MARK_LATE", "CLOSE", null}) {
            attemptId = UUID.randomUUID();
            final Instant closesAt = clock.instant().plus(TIME_LIMIT);
            start(closesAt, action).andExpect(status().isCreated());
            mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

            clock.set(closesAt.plus(Duration.ofMinutes(2)));
            sweep.closeOverdue();

            assertThat(evaluations()).as("on_time_limit %s", action).isZero();
            jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptId);
        }
    }

    // ------------------------------------------ HU102 pt2: CHALLENGE_ABORTED segun cause

    @Test
    @DisplayName("HU102 pt2: CHALLENGE_ABORTED con TIME_LIMIT_CLOSE cierra sin entrega; el alumno ve CLOSED_BY_ENGINE "
            + "y ya no guarda ni entrega")
    void timeLimitCloseClosesWithoutSubmission() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());

        clock.set(closesAt.plusSeconds(30));
        assertThat(expired.handle(aborted("TIME_LIMIT_CLOSE", null))).isTrue();
        assertThat(expired.handle(aborted("TIME_LIMIT_CLOSE", null))).as("un segundo aviso no cambia nada").isFalse();

        assertThat(evaluations()).isZero();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("CLOSED_BY_ENGINE"))
                .andExpect(jsonPath("$.submitted").value(false));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ATTEMPT_DEADLINE_PASSED"));
        assertThat(evaluations()).isZero();
        assertThat(finalizedEvents()).isZero();
    }

    @Test
    @DisplayName("HU102 pt2: CHALLENGE_ABORTED con LATE_DELIVERY_REJECTED marca la entrega tardia y el alumno ve "
            + "LATE_REJECTED sin nota")
    void lateDeliveryRejectedHidesTheGrade() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "MARK_LATE").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(draft(true))).andExpect(status().isOk());
        clock.set(closesAt.plus(Duration.ofMinutes(5)));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());

        assertThat(expired.handle(aborted("LATE_DELIVERY_REJECTED", clock.instant()))).isTrue();

        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("LATE_REJECTED"))
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").doesNotExist());
    }

    @Test
    @DisplayName("HU102 pt2: el sobre real del motor al rechazar una entrega tardia (cause en result) cierra el "
            + "intento como LATE_REJECTED")
    void theRealEngineLateRejectionEnvelopeIsApplied() throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "MARK_LATE").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        clock.set(closesAt.plus(Duration.ofMinutes(5)));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());

        assertThat(expired.handle(realEngineLateRejection())).isTrue();

        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("LATE_REJECTED"))
                .andExpect(jsonPath("$.grade").doesNotExist());
        mvc.perform(asEngine(get(BASE + "/attempts/" + attemptId + "/correction"))).andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "con respuestas: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("HU102 pt2 (review #106): una entrega tardia ya corregida y despues rechazada no se ofrece en "
            + "/correction, y la nota queda guardada")
    void aRejectedLateDeliveryAlreadyGradedHasNoCorrection(final boolean answered) throws Exception {
        final Instant closesAt = clock.instant().plus(TIME_LIMIT);
        start(closesAt, "MARK_LATE").andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());
        if (answered) {
            mvc.perform(asStudent(draft(true))).andExpect(status().isOk());
        }
        clock.set(closesAt.plus(Duration.ofMinutes(5)));
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit"))).andExpect(status().isOk());
        final String correction = BASE + "/attempts/" + attemptId + "/correction";
        mvc.perform(asEngine(get(correction))).andExpect(status().isOk());

        assertThat(expired.handle(aborted("LATE_DELIVERY_REJECTED", clock.instant()))).isTrue();

        mvc.perform(asEngine(get(correction))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attemptId)).isNotNull();
    }

    @Test
    @DisplayName("HU102 pt2: un cause desconocido en CHALLENGE_ABORTED se ignora")
    void anUnknownCauseIsIgnored() throws Exception {
        start(clock.instant().plus(TIME_LIMIT)).andExpect(status().isCreated());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

        assertThat(expired.handle(aborted("SOMETHING_NEW", null))).isFalse();

        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(jsonPath("$.status").value("OPEN"));
    }

    /**
     * El sobre de {@code CHALLENGE_ABORTED} con {@code closure_reason EXPIRED} y el {@code cause} del
     * acuerdo con G09.
     *
     * @param cause       el motivo del cierre
     * @param submittedAt la hora de la entrega rechazada, o {@code null}
     * @return el mensaje del topico
     */
    private String aborted(final String cause, final Instant submittedAt) {
        final String submitted = submittedAt == null ? "null" : "\"" + submittedAt + "\"";
        return """
                {"event_id": "%s", "event_type": "CHALLENGE_ABORTED", "event_version": 1,
                 "producer": "tema-03-challenges-service", "organization_id": "%s",
                 "payload": {"id_attempt": "%s", "challenge_type": "NORMAL", "content_type": "THEORETICAL",
                             "submitted_at": %s,
                             "result": {"status": null, "score": null, "closure_reason": "EXPIRED", "cause": "%s"}}}
                """.formatted(UUID.randomUUID(), TestOrganizations.PRIMARY_HEADER, attemptId, submitted, cause);
    }

    /**
     * El {@code CHALLENGE_ABORTED} tal cual lo publico el motor (develop 7ac37673) al rechazar una entrega
     * tardia en la prueba contra el motor real del 17/10; solo cambia el {@code id_attempt}.
     *
     * @return el mensaje del topico
     */
    private String realEngineLateRejection() {
        return """
                {"event_id":"%s","event_type":"CHALLENGE_ABORTED","event_version":1,
                 "organization_id":"%s",
                 "timestamp":"2026-10-18T01:34:22.800133700Z","producer":"tema-03-challenges-service",
                 "payload":{"resources":{"coins":0.00,"xp":0,"add_live":false,"subtract_live":false,"active_item":[]},
                  "id_user":"00000000-0000-4000-8000-000000000004","id_course":"c2639326-c796-4007-839f-fe113cb0bdb5",
                  "id_node":"143d6430-98a5-42b8-af5e-05607e8b2fcb","id_attempt":"%s",
                  "challenge_id":"bbbbbbbb-0000-4000-8000-000000000002","challenge_version":1,
                  "challenge_type":"NORMAL","content_type":"THEORETICAL","difficulty":"MEDIUM","mandatory":false,
                  "performed_by_user_id":null,"performed_by_role":"SYSTEM",
                  "result":{"status":null,"score":null,"completed_at":"2026-10-18T01:34:22.800133700Z","late":true,
                   "attempt_number":1,"resolution_time":0.0,"started_at":"2026-10-18T01:33:46.770840Z",
                   "submitted_at":"2026-10-18T01:33:47.398653Z","approval_threshold":70,"max_attempts":100,
                   "last_attempt":false,"closure_reason":"EXPIRED","closure_detail":null,
                   "cause":"LATE_DELIVERY_REJECTED"}}}
                """.formatted(UUID.randomUUID(), TestOrganizations.PRIMARY_HEADER, attemptId);
    }

    /**
     * El sobre de {@code ATTEMPT_EXPIRED} como lo publica el motor en {@code challenges.events}, sin
     * {@code on_time_limit} y con {@code expired_at} en la hora del reloj.
     *
     * @return el mensaje del topico
     */
    private String attemptExpired() {
        return attemptExpired(null, clock.instant());
    }

    /**
     * El sobre de {@code ATTEMPT_EXPIRED}.
     *
     * @param onTimeLimit la accion al vencer, o {@code null} si el motor no la manda
     * @param expiredAt   el {@code expired_at}
     * @return el mensaje del topico
     */
    private String attemptExpired(final String onTimeLimit, final Instant expiredAt) {
        final String action = onTimeLimit == null ? "" : ", \"on_time_limit\": \"" + onTimeLimit + "\"";
        return """
                {"event_id": "%s", "event_type": "ATTEMPT_EXPIRED", "event_version": 1, "timestamp": "%s",
                 "producer": "tema-03-challenges-service", "organization_id": "%s",
                 "payload": {"id_attempt": "%s", "content_type": "THEORETICAL", "expired_at": "%s"%s}}
                """.formatted(UUID.randomUUID(), clock.instant(), TestOrganizations.PRIMARY_HEADER, attemptId,
                expiredAt, action);
    }

    private Integer correctedEvents() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event WHERE kafka_key = ? "
                + "AND event_type = 'CHALLENGE_CORRECTED'", Integer.class, attemptId.toString());
    }

    private static MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                IdentityHeaders.PRINCIPAL_TYPE_SERVICE).header(IdentityHeaders.SERVICE_ID, ENGINE)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST));
    }

    private ResultActions start(final Instant closesAt) throws Exception {
        return start(closesAt, null);
    }

    private ResultActions start(final Instant closesAt, final String onTimeLimit) throws Exception {
        final String deadline = closesAt == null ? "" : ", \"closes_at\": \"" + closesAt + "\"";
        final String action = onTimeLimit == null ? "" : ", \"on_time_limit\": \"" + onTimeLimit + "\"";
        return mvc.perform(TestOrganizations.withPrimaryScope(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, ENGINE)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72%s%s}
                        """.formatted(attemptId, challengeId, STUDENT, deadline, action))));
    }

    private Integer evaluations() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.evaluation WHERE delivery_id = ?",
                Integer.class, attemptId);
    }

    private Integer finalizedEvents() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.outbox_event WHERE kafka_key = ? "
                + "AND event_type = 'ATTEMPT_FINALIZED'", Integer.class, attemptId.toString());
    }

    private MockHttpServletRequestBuilder draft(final boolean value) {
        return put(BASE + "/attempts/" + attemptId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"answers": [{"item_version_id": %s, "response": {"value": %s}}]}
                """.formatted(versionId, value));
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT)
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

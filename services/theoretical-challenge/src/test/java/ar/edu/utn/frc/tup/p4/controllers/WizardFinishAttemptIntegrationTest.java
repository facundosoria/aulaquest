package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU79 (#7237) - La ultima confirmacion cierra el intento del mago con el mismo cierre que la
 * entrega comun, y se publican {@code ATTEMPT_FINALIZED} y {@code CHALLENGE_CORRECTED}.
 *
 * <p>Cada pregunta vale 25 y tiene la correcta en la opcion N de "Pregunta del mago N": el test
 * sabe cual es la correcta sin pedirle la clave al servicio.</p>
 */
@SpringBootTest
class WizardFinishAttemptIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "133a2720-b31e-5004-aac1-1fff1094bdb8";
    private static final String STATEMENT = "Pregunta del mago ";
    private static final String FINALIZED = "ATTEMPT_FINALIZED";
    private static final String CORRECTED = "CHALLENGE_CORRECTED";
    private static final int TOTAL = 4;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private ItemRepository items;
    @Autowired
    private EvaluationService evaluations;
    @Autowired
    private JdbcTemplate jdbc;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private String teacher;
    private final List<Long> itemIds = new ArrayList<>();
    private final List<Long> versionIds = new ArrayList<>();
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();

    @BeforeEach
    void aTeacherWithFourWizardQuestions() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        for (int i = 0; i < TOTAL; i++) {
            final Instant now = Instant.now();
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
            item.addVersion(STATEMENT + i, ItemType.MULTIPLE_CHOICE,
                    "{\"options\":[\"a\",\"b\",\"c\",\"d\"]}", "{\"correct_index\":" + i + "}", now);
            final ItemEntity saved = items.save(item);
            itemIds.add(saved.getId());
            versionIds.add(saved.getLatestVersion().getId());
        }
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
        for (final Long itemId : itemIds) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU79 Escenario 4 / CA4: la ultima confirmacion cierra el intento, corrige y publica los dos eventos")
    void scenario4TheLastConfirmationClosesTheAttemptAndPublishesTheEvents() throws Exception {
        final UUID attempt = open(compose());
        // Tres correctas y una incorrecta: 75 sobre 100.
        answerAll(attempt, 1);

        assertThat(evaluationsOf(attempt)).isEqualTo(1);
        assertThat(eventsOf(attempt)).containsExactlyInAnyOrder(FINALIZED, CORRECTED);
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("GRADED"))
                .andExpect(jsonPath("$.grade").value(75.00));
    }

    @Test
    @DisplayName("HU79 CA4: antes de la ultima confirmacion el intento sigue abierto y no se publica nada")
    void beforeTheLastConfirmationNothingIsClosedNorPublished() throws Exception {
        final UUID attempt = open(compose());
        for (int i = 1; i < TOTAL; i++) {
            final Current next = current(attempt);
            confirm(attempt, next.version(), next.rightIndex()).andExpect(status().isOk());
        }

        assertThat(evaluationsOf(attempt)).isZero();
        assertThat(eventsOf(attempt)).isEmpty();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(jsonPath("$.status").value("OPEN"));
    }

    /**
     * Un doble clic en la ultima pregunta: la segunda confirmacion encuentra el intento ya cerrado
     * por la primera, devuelve el mismo resultado y no cierra ni publica otra vez.
     */
    @Test
    @DisplayName("HU79: confirmar otra vez la ultima pregunta devuelve lo mismo y no cierra ni publica dos veces")
    void confirmingTheLastQuestionAgainDoesNotCloseTwice() throws Exception {
        final UUID attempt = open(compose());
        final Current last = answerAllButLast(attempt);
        confirm(attempt, last.version(), last.rightIndex()).andExpect(jsonPath("$.finished").value(true));

        confirm(attempt, last.version(), last.rightIndex())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.finished").value(true));

        assertThat(evaluationsOf(attempt)).isEqualTo(1);
        assertThat(eventsOf(attempt)).containsExactlyInAnyOrder(FINALIZED, CORRECTED);
    }

    @Test
    @DisplayName("HU79: con el intento cerrado, cambiar una respuesta sigue dando 409")
    void changingAnAnswerAfterTheClosureIsStillAConflict() throws Exception {
        final UUID attempt = open(compose());
        final Current last = answerAllButLast(attempt);
        confirm(attempt, last.version(), last.rightIndex()).andExpect(status().isOk());

        confirm(attempt, last.version(), (last.rightIndex() + 1) % TOTAL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.ANSWER_LOCKED));
    }

    /**
     * Si el motor cierra el intento a la mitad, se corrige lo confirmado y el resto vale 0, y el
     * alumno ya no puede seguir confirmando.
     */
    @Test
    @DisplayName("HU79: si el motor cierra a la mitad, se corrige lo confirmado y no se puede seguir confirmando")
    void whenTheEngineClosesHalfwayOnlyTheConfirmedAnswersCount() throws Exception {
        final UUID attempt = open(compose());
        final Current first = current(attempt);
        confirm(attempt, first.version(), first.rightIndex()).andExpect(status().isOk());

        evaluations.expire(attempt);

        final Current second = current(attempt);
        confirm(attempt, second.version(), second.rightIndex()).andExpect(status().isConflict());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/result")))
                .andExpect(jsonPath("$.status").value("GRADED"))
                .andExpect(jsonPath("$.grade").value(25.00));
    }

    /**
     * La pregunta actual del alumno y su opcion correcta, sacada del enunciado.
     *
     * @param version    la pregunta actual
     * @param rightIndex la opcion correcta
     */
    private record Current(Long version, int rightIndex) {
    }

    /**
     * Responde todas las preguntas: bien salvo la de la posicion indicada, que va mal.
     *
     * @param attempt       el intento
     * @param wrongPosition la posicion, desde 1, que se responde mal
     */
    private void answerAll(final UUID attempt, final int wrongPosition) throws Exception {
        for (int position = 1; position <= TOTAL; position++) {
            final Current next = current(attempt);
            final int index = position == wrongPosition ? (next.rightIndex() + 1) % TOTAL : next.rightIndex();
            confirm(attempt, next.version(), index)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.finished").value(position == TOTAL));
        }
    }

    private Current answerAllButLast(final UUID attempt) throws Exception {
        for (int i = 1; i < TOTAL; i++) {
            final Current next = current(attempt);
            confirm(attempt, next.version(), next.rightIndex()).andExpect(status().isOk());
        }
        return current(attempt);
    }

    private Current current(final UUID attempt) throws Exception {
        final JsonNode body = mapper.readTree(mvc.perform(asStudent(get(
                        BASE + "/attempts/" + attempt + "/wizard/current")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        final String statement = body.at("/question/statement").asString();
        return new Current(body.at("/question/item_version_id").asLong(),
                Integer.parseInt(statement.substring(STATEMENT.length())));
    }

    private ResultActions confirm(final UUID attempt, final Long version, final int index) throws Exception {
        return mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/wizard/answers"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"item_version_id\": " + version + ", \"response\": {\"selected_index\": " + index + "}}"));
    }

    private int evaluationsOf(final UUID attempt) {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.evaluation WHERE delivery_id = ?",
                Integer.class, attempt);
    }

    private List<String> eventsOf(final UUID attempt) {
        return jdbc.queryForList("SELECT event_type FROM teoricos.outbox_event WHERE kafka_key = ?",
                String.class, attempt.toString());
    }

    private UUID compose() {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final List<ContentItemRequest> questions = new ArrayList<>();
        for (int i = 0; i < TOTAL; i++) {
            questions.add(new ContentItemRequest(versionIds.get(i), i + 1, new BigDecimal("25.00")));
        }
        composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challenge, questions, null, "WIZARD"));
        return challenge;
    }

    private UUID open(final UUID challenge) throws Exception {
        final UUID attempt = UUID.randomUUID();
        attempts.add(attempt);
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\": \"" + attempt + "\", \"theoretical_challenge_id\": \"" + challenge
                                + "\", \"student_id\": \"" + STUDENT + "\", \"correction_deadline_hours\": 72, \"closes_at\": null}"))
                .andExpect(status().isCreated());
        return attempt;
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

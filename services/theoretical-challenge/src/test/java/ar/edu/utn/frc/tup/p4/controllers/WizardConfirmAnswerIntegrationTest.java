package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.WizardAttemptErrors;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU79 (#7236) - {@code POST /attempts/{attemptId}/wizard/answers} de punta a punta por HTTP: la
 * correccion inmediata, el bloqueo de la respuesta, la idempotencia y que no se puede saltear.
 *
 * <p>Cada pregunta se carga con su enunciado "Pregunta del mago N" y la correcta en la opcion N,
 * asi el test sabe cual es la correcta de la pregunta actual sin pedirle la clave al servicio.</p>
 */
@SpringBootTest
class WizardConfirmAnswerIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "81fb7b71-7f27-52fe-933e-3271e1af523a";
    private static final String STATEMENT = "Pregunta del mago ";
    private static final int TOTAL = 4;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private ItemRepository items;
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
            // La ultima confirmacion cierra el intento (#7237): tambien queda su evaluacion.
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
    @DisplayName("HU79 Escenario 1 / CA2: confirma una correcta, se le informa que acerto y pasa a la pregunta 2")
    void scenario1ARightAnswerIsReportedAndTheQuizAdvances() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);

        confirm(attempt, first.version(), first.rightIndex())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_version_id").value(first.version()))
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.total").value(TOTAL))
                .andExpect(jsonPath("$.finished").value(false));

        mvc.perform(asStudent(get(currentPath(attempt))))
                .andExpect(jsonPath("$.position").value(2));
    }

    @Test
    @DisplayName("HU79 CA2: una incorrecta se informa como incorrecta, sin revelar cual era la correcta")
    void aWrongAnswerIsReportedWithoutRevealingTheRightOne() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);

        final String body = confirm(attempt, first.version(), (first.rightIndex() + 1) % TOTAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andReturn().getResponse().getContentAsString();

        assertFalse(body.contains("correct_index"), "viajo la clave de correccion: " + body);
        assertFalse(body.contains("criterion"), "viajo el criterio: " + body);
    }

    @Test
    @DisplayName("HU79 Escenario 2 / CA3: confirmar la pregunta siguiente da 409 y el intento sigue en la misma")
    void scenario2SkippingAQuestionIsAConflict() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);
        final Long another = versionIds.stream()
                .map(bank -> copyIn(attempt, bank))
                .filter(version -> !version.equals(first.version()))
                .findFirst().orElseThrow();

        confirm(attempt, another, 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.NOT_CURRENT_QUESTION));

        mvc.perform(asStudent(get(currentPath(attempt))))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.question.item_version_id").value(first.version()));
    }

    @Test
    @DisplayName("HU79 Escenario 3 / CA3: confirmar otra vez con otra opcion da 409 y la respuesta no cambia")
    void scenario3ChangingAConfirmedAnswerIsAConflict() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);
        confirm(attempt, first.version(), first.rightIndex()).andExpect(status().isOk());

        confirm(attempt, first.version(), (first.rightIndex() + 1) % TOTAL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.ANSWER_LOCKED));

        // La respuesta guardada sigue siendo la primera: repetirla da el mismo resultado.
        confirm(attempt, first.version(), first.rightIndex())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true));
    }

    @Test
    @DisplayName("HU79: confirmar otra vez la misma respuesta devuelve el mismo resultado sin avanzar")
    void confirmingTheSameAnswerAgainIsIdempotent() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);
        confirm(attempt, first.version(), first.rightIndex()).andExpect(status().isOk());

        confirm(attempt, first.version(), first.rightIndex())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.finished").value(false));

        mvc.perform(asStudent(get(currentPath(attempt))))
                .andExpect(jsonPath("$.position").value(2));
    }

    @Test
    @DisplayName("HU79: al confirmar la ultima pregunta se informa que no quedan preguntas")
    void confirmingTheLastQuestionReportsThatTheQuizIsFinished() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        for (int i = 1; i < TOTAL; i++) {
            final Current next = current(attempt);
            confirm(attempt, next.version(), next.rightIndex()).andExpect(jsonPath("$.finished").value(false));
        }
        final Current last = current(attempt);

        confirm(attempt, last.version(), last.rightIndex())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(TOTAL))
                .andExpect(jsonPath("$.finished").value(true));

        mvc.perform(asStudent(get(currentPath(attempt))))
                .andExpect(jsonPath("$.finished").value(true))
                .andExpect(jsonPath("$.question").doesNotExist());
    }

    @Test
    @DisplayName("HU79: confirmar en un cuestionario comun da 409 con la clave del mago")
    void confirmingOnAStandardQuizIsAConflict() throws Exception {
        final UUID attempt = open(compose("STANDARD"));

        confirm(attempt, copyIn(attempt, versionIds.getFirst()), 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.NOT_WIZARD));
    }

    /**
     * @param response una respuesta que no es un objeto JSON
     */
    @ParameterizedTest(name = "response {0}")
    @ValueSource(strings = {"null", "2", "\"2\"", "[2]"})
    @DisplayName("HU79: una respuesta que no es un objeto JSON da 400")
    void aResponseThatIsNotAnObjectIsABadRequest(final String response) throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);

        mvc.perform(asStudent(post(answersPath(attempt))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"item_version_id\": " + first.version() + ", \"response\": " + response + "}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU79: una confirmacion sin item_version_id da 400")
    void aConfirmationWithoutTheQuestionIsABadRequest() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        current(attempt);

        mvc.perform(asStudent(post(answersPath(attempt))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"response\": {\"selected_index\": 0}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU79 (HU18-CA3): otro alumno recibe 403 al confirmar en un intento ajeno")
    void anotherStudentIsForbidden() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);

        mvc.perform(as(post(answersPath(attempt)), "student-other", "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content(answer(first.version(), 0)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU79 (HU18-CA3): un profesor recibe 403 al confirmar")
    void aTeacherIsForbidden() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);

        mvc.perform(as(post(answersPath(attempt)), teacher, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON).content(answer(first.version(), 0)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU79 (HU18-CA3): un microservicio con token de servicio recibe 403 al confirmar")
    void aServiceIsForbidden() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final Current first = current(attempt);

        mvc.perform(post(answersPath(attempt))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content(answer(first.version(), 0)))
                .andExpect(status().isForbidden());
    }

    /**
     * La pregunta actual del alumno y su opcion correcta, sacada del enunciado.
     *
     * @param version    la pregunta actual
     * @param rightIndex la opcion correcta
     */
    private record Current(Long version, int rightIndex) {
    }

    private Current current(final UUID attempt) throws Exception {
        final JsonNode body = mapper.readTree(mvc.perform(asStudent(get(currentPath(attempt))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        final String statement = body.at("/question/statement").asString();
        return new Current(body.at("/question/item_version_id").asLong(),
                Integer.parseInt(statement.substring(STATEMENT.length())));
    }

    private ResultActions confirm(final UUID attempt, final Long version, final int index) throws Exception {
        return mvc.perform(asStudent(post(answersPath(attempt))).contentType(MediaType.APPLICATION_JSON)
                .content(answer(version, index)));
    }

    private static String answer(final Long version, final int index) {
        return "{\"item_version_id\": " + version + ", \"response\": {\"selected_index\": " + index + "}}";
    }

    private static String currentPath(final UUID attempt) {
        return BASE + "/attempts/" + attempt + "/wizard/current";
    }

    private static String answersPath(final UUID attempt) {
        return BASE + "/attempts/" + attempt + "/wizard/answers";
    }

    /**
     * HU50 (CI-72): el contenido usa una copia de cada pregunta del banco.
     *
     * @param attempt       el intento
     * @param bankVersionId la version del banco que se eligio al componer
     * @return la version de la copia en el contenido del intento
     */
    private long copyIn(final UUID attempt, final long bankVersionId) {
        final UUID contentId = jdbc.queryForObject(
                "SELECT content_id FROM teoricos.draft_attempt WHERE delivery_id = ?", UUID.class, attempt);
        return ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
    }

    private UUID compose(final String mode) {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final List<ContentItemRequest> questions = new ArrayList<>();
        for (int i = 0; i < TOTAL; i++) {
            questions.add(new ContentItemRequest(versionIds.get(i), i + 1, new BigDecimal("25.00")));
        }
        composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challenge, questions, null, mode));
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

    private MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return as(request, STUDENT, "STUDENT");
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final String user,
                                                    final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, user).header(IdentityHeaders.USER_ROLES, role);
    }
}

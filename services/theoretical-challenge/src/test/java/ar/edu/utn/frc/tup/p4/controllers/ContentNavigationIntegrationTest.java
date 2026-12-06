package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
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
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU74: el profesor elige la navegacion (FREE o FORWARD_ONLY) y la forma del nivel (WALKWAY o
 * TOWER) al componer; el alumno ve esos datos, y con FORWARD_ONLY el back rechaza cambiar o
 * borrar una respuesta ya dada en el borrador. Sobre H2, de punta a punta por HTTP.
 */
@SpringBootTest
class ContentNavigationIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final String PRICE_SIXTY = "60.00";
    private static final String PRICE_FORTY = "40.00";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    private MockMvc mvc;
    private String teacher;
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();
    private final List<Long> bankItems = new ArrayList<>();
    private Long bankFirst;
    private Long bankSecond;

    /** Dos preguntas del banco, de 60 y 40 puntos, para componer cada contenido del test. */
    @BeforeEach
    void aTeacherWithTwoQuestions() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        bankFirst = trueFalse("Java compila a bytecode", true);
        bankSecond = trueFalse("Java es interpretado linea por linea", false);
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
        for (final Long itemId : bankItems) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU74: POST, listado y puntos devuelven el modo de presentacion, la navegacion y la forma del nivel elegidos")
    void theComposeListAndPointsResponsesCarryTheChosenModes() throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final String created = mvc.perform(asTeacher(post(BASE + "/contents").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challenge_id": "%s", "items": [{"item_version_id": %s, "order": 1, "points": 60.00},
                                 {"item_version_id": %s, "order": 2, "points": 40.00}],
                                 "presentation_mode": "ARCADE", "navigation": "FORWARD_ONLY", "level_kind": "TOWER"}
                                """.formatted(challenge, bankFirst, bankSecond))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.presentation_mode").value("ARCADE"))
                .andExpect(jsonPath("$.navigation").value("FORWARD_ONLY"))
                .andExpect(jsonPath("$.level_kind").value("TOWER"))
                .andReturn().getResponse().getContentAsString();
        final UUID contentId = UUID.fromString(jsonMapper.readTree(created).get("content_id").asString());

        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].content_id").value(contentId.toString()))
                .andExpect(jsonPath("$.items[0].presentation_mode").value("ARCADE"))
                .andExpect(jsonPath("$.items[0].navigation").value("FORWARD_ONLY"))
                .andExpect(jsonPath("$.items[0].level_kind").value("TOWER"));

        mvc.perform(asTeacher(put(BASE + "/contents/" + contentId + "/points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items": [{"item_version_id": %s, "points": 50.00},
                                 {"item_version_id": %s, "points": 50.00}]}
                                """.formatted(copyOf(contentId, bankFirst), copyOf(contentId, bankSecond)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presentation_mode").value("ARCADE"))
                .andExpect(jsonPath("$.navigation").value("FORWARD_ONLY"))
                .andExpect(jsonPath("$.level_kind").value("TOWER"));
    }

    @Test
    @DisplayName("HU74: sin los campos nuevos, el POST y el listado devuelven CLASSIC, FREE y WALKWAY")
    void theComposeAndListResponsesCarryTheDefaults() throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        mvc.perform(asTeacher(post(BASE + "/contents").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challenge_id": "%s", "items": [{"item_version_id": %s, "order": 1, "points": 100.00}]}
                                """.formatted(challenge, bankFirst))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.presentation_mode").value("CLASSIC"))
                .andExpect(jsonPath("$.navigation").value("FREE"))
                .andExpect(jsonPath("$.level_kind").value("WALKWAY"));

        mvc.perform(asTeacher(get(BASE + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].presentation_mode").value("CLASSIC"))
                .andExpect(jsonPath("$.items[0].navigation").value("FREE"))
                .andExpect(jsonPath("$.items[0].level_kind").value("WALKWAY"));
    }

    @Test
    @DisplayName("HU74: navegacion y forma del nivel elegidas por el profesor viajan a la vista del profesor y a la del alumno")
    void theChosenNavigationAndLevelAreReadBack() throws Exception {
        final UUID contentId = compose(PresentationMode.ARCADE, NavigationMode.FORWARD_ONLY, LevelKind.TOWER);

        mvc.perform(asTeacher(get(BASE + "/contents/" + contentId + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presentation_mode").value("ARCADE"))
                .andExpect(jsonPath("$.navigation").value("FORWARD_ONLY"))
                .andExpect(jsonPath("$.level_kind").value("TOWER"));

        final UUID attempt = open(challengeOf(contentId));
        mvc.perform(asStudent(get(attemptPath(attempt, "/student-view"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presentation_mode").value("ARCADE"))
                .andExpect(jsonPath("$.navigation").value("FORWARD_ONLY"))
                .andExpect(jsonPath("$.level_kind").value("TOWER"));
    }

    @Test
    @DisplayName("HU74: la vista del alumno trae challenge_id, el desafio del contenido, para pedir su mundo a Roadmap")
    void theStudentViewCarriesTheChallengeOfTheContent() throws Exception {
        final UUID contentId = compose(PresentationMode.ARCADE, NavigationMode.FREE, LevelKind.WALKWAY);
        final UUID challenge = challengeOf(contentId);
        final UUID attempt = open(challenge);

        mvc.perform(asStudent(get(attemptPath(attempt, "/student-view"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(challenge.toString()))
                .andExpect(jsonPath("$.content_id").value(contentId.toString()));
    }

    @Test
    @DisplayName("HU74: sin navegacion ni forma del nivel el contenido queda FREE, WALKWAY y CLASSIC")
    void withoutTheNewFieldsTheDefaultsApply() throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(bankFirst, 1, new BigDecimal(PRICE_SIXTY)),
                new ContentItemRequest(bankSecond, 2, new BigDecimal(PRICE_FORTY))), null)).contentId();

        mvc.perform(asTeacher(get(BASE + "/contents/" + contentId + "/teacher-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presentation_mode").value("CLASSIC"))
                .andExpect(jsonPath("$.navigation").value("FREE"))
                .andExpect(jsonPath("$.level_kind").value("WALKWAY"));
    }

    @Test
    @DisplayName("HU74: un valor de navegacion o de forma del nivel que no existe da 400 al componer")
    void anUnknownNavigationOrLevelIsRejected() throws Exception {
        final String body = """
                {"challenge_id": "%s", "items": [{"item_version_id": %s, "order": 1, "points": 100.00}],
                 "navigation": "%s"}
                """;
        mvc.perform(asTeacher(post(BASE + "/contents").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(UUID.randomUUID(), bankFirst, "SIDEWAYS"))))
                .andExpect(status().isBadRequest());
        mvc.perform(asTeacher(post(BASE + "/contents").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(UUID.randomUUID(), bankFirst, "FREE")
                                .replace("\"navigation\": \"FREE\"", "\"level_kind\": \"CASTLE\""))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU74 FORWARD_ONLY: responder una pregunta nueva se permite, y repetir la misma respuesta tambien")
    void answeringNewQuestionsAndRepeatingIsAllowed() throws Exception {
        final UUID contentId = compose(PresentationMode.CLASSIC, NavigationMode.FORWARD_ONLY, LevelKind.WALKWAY);
        final UUID attempt = open(challengeOf(contentId));
        final Long first = copyOf(contentId, bankFirst);
        final Long second = copyOf(contentId, bankSecond);

        save(attempt, answer(first, true)).andExpect(status().isOk());
        save(attempt, answer(first, true), answer(second, false)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("HU74 FORWARD_ONLY: cambiar una respuesta ya dada da 409 y el borrador queda como estaba")
    void changingAGivenAnswerIsRejected() throws Exception {
        final UUID contentId = compose(PresentationMode.CLASSIC, NavigationMode.FORWARD_ONLY, LevelKind.WALKWAY);
        final UUID attempt = open(challengeOf(contentId));
        final Long first = copyOf(contentId, bankFirst);
        final Long second = copyOf(contentId, bankSecond);
        save(attempt, answer(first, true)).andExpect(status().isOk());

        save(attempt, answer(first, false), answer(second, true)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("answers: attempt.navigation.forward_only"));
        mvc.perform(asStudent(get(attemptPath(attempt, "/student-view"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.answers[0].response.value").value(true))
                .andExpect(jsonPath("$.draft.answers.length()").value(1));
    }

    @Test
    @DisplayName("HU74 FORWARD_ONLY: omitir una respuesta ya dada, para borrarla, da 409")
    void droppingAGivenAnswerIsRejected() throws Exception {
        final UUID contentId = compose(PresentationMode.CLASSIC, NavigationMode.FORWARD_ONLY, LevelKind.WALKWAY);
        final UUID attempt = open(challengeOf(contentId));
        final Long first = copyOf(contentId, bankFirst);
        final Long second = copyOf(contentId, bankSecond);
        save(attempt, answer(first, true)).andExpect(status().isOk());

        save(attempt, answer(second, false)).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("HU74 FREE: cambiar una respuesta ya dada se permite, como siempre")
    void freeContentAllowsChangingAnAnswer() throws Exception {
        final UUID contentId = compose(PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY);
        final UUID attempt = open(challengeOf(contentId));
        final Long first = copyOf(contentId, bankFirst);
        save(attempt, answer(first, true)).andExpect(status().isOk());

        save(attempt, answer(first, false)).andExpect(status().isOk());
    }

    private UUID compose(final PresentationMode presentation, final NavigationMode navigation, final LevelKind level) {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        return composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challenge, List.of(
                new ContentItemRequest(bankFirst, 1, new BigDecimal(PRICE_SIXTY)),
                new ContentItemRequest(bankSecond, 2, new BigDecimal(PRICE_FORTY))),
                null, presentation, navigation, level)).contentId();
    }

    private UUID challengeOf(final UUID contentId) {
        return UUID.fromString(jdbc.queryForObject(
                "SELECT CAST(challenge_id AS VARCHAR) FROM teoricos.contents WHERE id = CAST(? AS UUID)",
                String.class, contentId.toString()));
    }

    private Long copyOf(final UUID contentId, final Long bankVersion) {
        return ComposedCopies.versionIn(jdbc, contentId, bankVersion);
    }

    private Long trueFalse(final String statement, final boolean correct) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, Instant.now());
        item.addVersion(statement, ItemType.TRUE_FALSE, "{}", "{\"correctValue\":" + correct + "}", Instant.now());
        final ItemEntity saved = items.save(item);
        bankItems.add(saved.getId());
        return saved.getLatestVersion().getId();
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
                        .content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attempt, challenge, STUDENT)))
                .andExpect(status().isCreated());
        // La primera lectura del alumno fija las versiones presentadas; el borrador se guarda despues.
        mvc.perform(asStudent(get(attemptPath(attempt, "/student-view")))).andExpect(status().isOk());
        return attempt;
    }

    private static String answer(final Long version, final boolean value) {
        return "{\"item_version_id\": %s, \"response\": {\"value\": %s}}".formatted(version, value);
    }

    private ResultActions save(final UUID attempt, final String... answers)
            throws Exception {
        return mvc.perform(asStudent(put(attemptPath(attempt, "/draft"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"answers\": [" + String.join(",", answers) + "]}")));
    }

    private static String attemptPath(final UUID attempt, final String suffix) {
        return BASE + "/attempts/" + attempt + suffix;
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

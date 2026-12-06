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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU79 (#7536) - En un intento del mago, los caminos del cuestionario comun quedan cerrados: la
 * vista con todas las preguntas, el borrador libre y la entrega responden 409. En un cuestionario
 * comun siguen funcionando igual.
 */
@SpringBootTest
class WizardCommonPathsClosedIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "a2a75893-0fde-57ae-bc9c-0708e6983507";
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
    void aTeacherWithFourWizardReadyQuestions() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        for (int i = 0; i < TOTAL; i++) {
            final Instant now = Instant.now();
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
            item.addVersion("Pregunta del mago " + i, ItemType.MULTIPLE_CHOICE,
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
    @DisplayName("HU79 Escenario 5 / CA6: en el mago, la vista con todas las preguntas responde 409")
    void scenario5TheFullStudentViewIsClosed() throws Exception {
        final UUID attempt = open(compose("WIZARD"));

        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.SEQUENTIAL_ONLY))
                .andExpect(jsonPath("$.questions").doesNotExist());
    }

    @Test
    @DisplayName("HU79 Escenario 5 / CA6: en el mago, guardar el borrador libre responde 409 y no cambia nada")
    void scenario5TheFreeDraftIsClosed() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final long first = currentVersion(attempt);
        confirm(attempt, first);

        mvc.perform(asStudent(put(BASE + "/attempts/" + attempt + "/draft")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\": [{\"item_version_id\": " + first
                                + ", \"response\": {\"selected_index\": 3}}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.SEQUENTIAL_ONLY));

        // La respuesta confirmada sigue igual y el intento sigue en la pregunta 2.
        assertThat(jdbc.queryForObject("SELECT answers FROM teoricos.draft_attempt WHERE delivery_id = ?",
                String.class, attempt)).contains("\"selected_index\":" + 0);
        mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/wizard/current")))
                .andExpect(jsonPath("$.position").value(2));
    }

    @Test
    @DisplayName("HU79 Escenario 5 / CA6: en el mago, la entrega responde 409 y no cierra el intento")
    void scenario5TheSubmissionIsClosed() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        confirm(attempt, currentVersion(attempt));

        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.SEQUENTIAL_ONLY));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.evaluation WHERE delivery_id = ?",
                Integer.class, attempt)).isZero();
    }

    /** CA6, la otra mitad: los caminos del cuestionario comun siguen funcionando igual que hoy. */
    @Test
    @DisplayName("HU79 CA6: en un cuestionario comun la vista, el borrador y la entrega siguen funcionando")
    void aStandardQuizStillUsesTheCommonPaths() throws Exception {
        final UUID attempt = open(compose("STANDARD"));

        final JsonNode view = mapper.readTree(mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions.length()").value(TOTAL))
                .andReturn().getResponse().getContentAsString());
        final long version = view.at("/questions/0/item_version_id").asLong();
        mvc.perform(asStudent(put(BASE + "/attempts/" + attempt + "/draft")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\": [{\"item_version_id\": " + version
                                + ", \"response\": {\"selected_index\": 0}}]}"))
                .andExpect(status().isOk());
        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("GRADED"));
    }

    private long currentVersion(final UUID attempt) throws Exception {
        return mapper.readTree(mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/wizard/current")))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString())
                .at("/question/item_version_id").asLong();
    }

    private void confirm(final UUID attempt, final long version) throws Exception {
        mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/wizard/answers"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"item_version_id\": " + version + ", \"response\": {\"selected_index\": 0}}"))
                .andExpect(status().isOk());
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

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

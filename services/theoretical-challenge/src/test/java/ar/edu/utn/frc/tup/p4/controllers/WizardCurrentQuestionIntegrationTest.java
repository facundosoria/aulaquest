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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU79 (#7235) - {@code GET /attempts/{attemptId}/wizard/current} de punta a punta por HTTP: la
 * pregunta actual del alumno dueno, y la autorizacion en los dos sentidos (HU18-CA3).
 */
@SpringBootTest
class WizardCurrentQuestionIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "54b463f0-6e50-5735-9076-90739bf42812";
    private static final int TOTAL = 4;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private ItemRepository items;
    @Autowired
    private JdbcTemplate jdbc;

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
    @DisplayName("HU79 CA1: el alumno dueno lee la pregunta actual, 1 de 4, sin la clave y sin cache")
    void theOwnerReadsTheCurrentQuestion() throws Exception {
        final UUID attempt = open(compose("WIZARD"));

        mvc.perform(as(get(current(attempt)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.total").value(TOTAL))
                .andExpect(jsonPath("$.finished").value(false))
                .andExpect(jsonPath("$.question.item_version_id").isNumber())
                .andExpect(jsonPath("$.question.payload.options.length()").value(TOTAL))
                .andExpect(jsonPath("$.question.criterion").doesNotExist())
                .andExpect(jsonPath("$.questions").doesNotExist());
    }

    @Test
    @DisplayName("HU79 CA5: leer dos veces devuelve la misma pregunta: el alumno retoma donde estaba")
    void readingTwiceReturnsTheSameQuestion() throws Exception {
        final UUID attempt = open(compose("WIZARD"));
        final String first = mvc.perform(as(get(current(attempt)), STUDENT, "STUDENT"))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(as(get(current(attempt)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(result -> assertEquals(first,
                        result.getResponse().getContentAsString()));
    }

    @Test
    @DisplayName("HU79 (HU18-CA3): otro alumno recibe 403 al leer un intento ajeno")
    void anotherStudentIsForbidden() throws Exception {
        final UUID attempt = open(compose("WIZARD"));

        mvc.perform(as(get(current(attempt)), "student-other", "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU79 (HU18-CA3): un profesor recibe 403: solo un alumno resuelve el mago")
    void aTeacherIsForbidden() throws Exception {
        final UUID attempt = open(compose("WIZARD"));

        mvc.perform(as(get(current(attempt)), teacher, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU79 (HU18-CA3): un microservicio con token de servicio recibe 403")
    void aServiceIsForbidden() throws Exception {
        final UUID attempt = open(compose("WIZARD"));

        mvc.perform(get(current(attempt))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU79: un intento que no existe da 404")
    void anUnknownAttemptIsNotFound() throws Exception {
        mvc.perform(as(get(current(UUID.randomUUID())), STUDENT, "STUDENT"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("HU79: un intento de un cuestionario comun da 409 con la clave del mago")
    void aStandardQuizIsAConflict() throws Exception {
        final UUID attempt = open(compose("STANDARD"));

        mvc.perform(as(get(current(attempt)), STUDENT, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(WizardAttemptErrors.NOT_WIZARD));
    }

    private static String current(final UUID attempt) {
        return BASE + "/attempts/" + attempt + "/wizard/current";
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
                        .content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72, "closes_at": null}
                                """.formatted(attempt, challenge, STUDENT)))
                .andExpect(status().isCreated());
        return attempt;
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final String user,
                                                    final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, user).header(IdentityHeaders.USER_ROLES, role);
    }
}

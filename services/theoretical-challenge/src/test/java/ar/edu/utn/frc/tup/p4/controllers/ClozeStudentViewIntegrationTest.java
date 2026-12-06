package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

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
 * HU40 y HU74: la vista del alumno de un CLOZE trae el subtipo de cada hueco, para que el front
 * elija su control, y nada de la clave: ni puntos, ni criterio, ni la respuesta correcta.
 */
@SpringBootTest
class ClozeStudentViewIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "8878ae42-40b6-53f5-beda-317674bfee3e";
    private static final String PAYLOAD = """
            {"text": "Java corre en la {0}, compila a {1}, responde {2} y su version es {3}",
             "blanks": [
               {"payload": {"options": ["JVM", "CLR", "V8"]}},
               {"payload": {}},
               {"payload": {}},
               {"payload": {}}
             ]}
            """;
    private static final String CRITERION = """
            {"totalPoints": 100, "blanks": [
               {"type": "MULTIPLE_CHOICE", "points": 25, "criterion": {"correctIndex": 0}},
               {"type": "TRUE_FALSE", "points": 25, "criterion": {"correctValue": true}},
               {"type": "SHORT_ANSWER", "points": 25, "criterion": {"answers": ["Java"]}},
               {"type": "NUMERIC", "points": 25, "criterion": {"expectedValue": 42.0, "tolerance": 0.5}}
             ]}
            """;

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
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();
    private final List<Long> bankItems = new ArrayList<>();

    @BeforeEach
    void aTeacher() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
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
        for (final Long itemId : bankItems) {
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU40 y HU74: la vista del alumno trae el subtipo de cada hueco y ninguna clave")
    void theStudentGetsEachBlankSubtypeAndNoKey() throws Exception {
        final Long bankVersion = cloze();
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        composer.compose(TestOrganizations.PRIMARY, teacher,
                new ComposeContentRequest(challenge, List.of(new ContentItemRequest(bankVersion, 1, new BigDecimal("100.00")))));
        final UUID attempt = open(challenge);

        final String body = mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].type").value("CLOZE"))
                .andExpect(jsonPath("$.questions[0].payload.blanks[0].type").value("MULTIPLE_CHOICE"))
                .andExpect(jsonPath("$.questions[0].payload.blanks[1].type").value("TRUE_FALSE"))
                .andExpect(jsonPath("$.questions[0].payload.blanks[2].type").value("SHORT_ANSWER"))
                .andExpect(jsonPath("$.questions[0].payload.blanks[3].type").value("NUMERIC"))
                .andExpect(jsonPath("$.questions[0].payload.blanks[0].points").doesNotExist())
                .andExpect(jsonPath("$.questions[0].payload.blanks[0].criterion").doesNotExist())
                .andExpect(jsonPath("$.questions[0].payload.blanks[0].payload.options").isArray())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("criterion", "correctIndex", "correctValue", "expectedValue", "\"answers\"",
                "tolerance");
    }

    private Long cloze() {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, Instant.now());
        item.addVersion("Completa la frase", ItemType.CLOZE, PAYLOAD, CRITERION, Instant.now());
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
        return attempt;
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

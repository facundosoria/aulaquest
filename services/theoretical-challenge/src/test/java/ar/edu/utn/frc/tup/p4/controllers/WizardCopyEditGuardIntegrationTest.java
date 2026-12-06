package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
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

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU52 (CI-68, HU78) de punta a punta sobre H2: desde que se corrige con la version vigente de la
 * copia, editarla podria darle a un cuestionario del mago puntaje parcial o una penalizacion que
 * la composicion no deja. La edicion se rechaza con 409, sin version nueva ni auditoria, y la
 * misma pregunta en un cuestionario comun se sigue editando.
 */
@SpringBootTest
class WizardCopyEditGuardIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";

    private static final String PAYLOAD = "{\"options\": [\"Escarcha\", \"Fuego\", \"Rayo\", \"Viento\"]}";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    private MockMvc mvc;
    private String teacher;
    private Long bankItemId;
    private Long bankVersionId;
    private UUID wizardChallenge;
    private UUID standardChallenge;

    @BeforeEach
    void aBankQuestionThatFitsTheWizard() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Que hechizo congela", ItemType.MULTIPLE_CHOICE, PAYLOAD.replace(" ", ""),
                "{\"correct_index\":1}", now);
        final ItemEntity saved = items.save(item);
        bankItemId = saved.getId();
        bankVersionId = saved.getLatestVersion().getId();
        wizardChallenge = UUID.randomUUID();
        standardChallenge = UUID.randomUUID();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        for (final UUID challenge : new UUID[] {wizardChallenge, standardChallenge}) {
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
            jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
            jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        }
        jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE id = ? OR source_item_id = ?)", bankItemId, bankItemId);
        ComposedCopies.deleteCopiesOf(jdbc, bankItemId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", bankItemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", bankItemId);
    }

    @Test
    @DisplayName("HU52 (CI-68, HU78): en el mago, una edicion con pesos o con penalizacion da 409 y no crea version ni auditoria")
    void aWizardCopyCannotBeEditedIntoPartialScoringOrAPenalty() throws Exception {
        final long copy = copyIn(compose(wizardChallenge, "WIZARD"));

        editExpecting(copy, "{\"correct_index\": 0, \"weights\": [50, 50, 0, 0]}", 409)
                .andExpect(jsonPath("$.message").value("quiz_mode: content.wizard.single_correct"));
        editExpecting(copy, "{\"correct_index\": 0, \"scoring\": {\"mode\": \"SINGLE\", \"floor\": -100}}", 409)
                .andExpect(jsonPath("$.message").value("quiz_mode: content.wizard.penalty_not_allowed"));

        assertThat(versionsOf(copy)).as("sin version nueva").isEqualTo(1);
        assertThat(updatesAudited(copy)).as("sin auditoria de la edicion").isZero();
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68, HU78): en el mago, arreglar cual es la correcta se acepta")
    void aWizardCopyCanStillHaveItsKeyFixed() throws Exception {
        final long copy = copyIn(compose(wizardChallenge, "WIZARD"));

        editExpecting(copy, "{\"correct_index\": 0}", 200);

        assertThat(versionsOf(copy)).isEqualTo(2);
    }

    @Test
    @DisplayName("HU52 (CI-68, HU78): la misma pregunta en un cuestionario comun puede pasar a corregirse por pesos")
    void aStandardCopyCanStillChangeItsScoring() throws Exception {
        final long copy = copyIn(compose(standardChallenge, "STANDARD"));

        editExpecting(copy, "{\"correct_index\": 0, \"weights\": [50, 50, 0, 0]}", 200);

        assertThat(versionsOf(copy)).isEqualTo(2);
    }

    private UUID compose(final UUID challenge, final String quizMode) throws Exception {
        final String response = mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challenge_id": "%s", "quiz_mode": "%s",
                                 "items": [{"item_version_id": %d, "order": 1, "points": 100.00}]}
                                """.formatted(challenge, quizMode, bankVersionId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(response).path("content_id").asText());
    }

    /** El item de la copia que quedo en el contenido. */
    private long copyIn(final UUID contentId) {
        final long version = ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
        return jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class, version);
    }

    private ResultActions editExpecting(final long copy, final String criterion, final int expected) throws Exception {
        return mvc.perform(asTeacher(put(BASE + "/items/" + copy)).contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed("""
                                {"type": "MULTIPLE_CHOICE", "statement": "Que hechizo congela",
                                 "payload": %s, "criterion": %s}
                                """.formatted(PAYLOAD, criterion))))
                .andExpect(status().is(expected));
    }

    private int versionsOf(final long itemId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class, itemId);
    }

    private int updatesAudited(final long itemId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_audit WHERE item_id = ? AND operation = 'UPDATE'",
                Integer.class, itemId);
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}

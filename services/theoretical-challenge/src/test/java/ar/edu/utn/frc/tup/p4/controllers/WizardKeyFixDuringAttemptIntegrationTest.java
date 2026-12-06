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
 * HU52 (CI-68, opcion C) de punta a punta por HTTP sobre H2: en el mago el alumno sabe si acerto al
 * confirmar cada pregunta, y eso decide el hechizo de la siguiente. Por eso no se puede cambiar la
 * clave de una pregunta que un intento abierto ya confirmo; si todavia no llego a ella, si. Despues
 * del cierre la clave se puede arreglar, y repetir una confirmacion devuelve lo que quedo en la nota.
 */
@SpringBootTest
class WizardKeyFixDuringAttemptIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "05cb3511-8746-59b4-8dec-14de63f0f38f";
    private static final String STATEMENT = "Pregunta ";
    private static final String PAYLOAD = "{\"options\": [\"a\", \"b\", \"c\", \"d\"]}";
    private static final String IN_PROGRESS = "quiz_mode: content.wizard.attempts_in_progress";
    private static final int TOTAL = 2;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private String teacher;
    private UUID challenge;
    private UUID attempt;
    private final List<Long> bankItems = new ArrayList<>();
    private final List<Long> bankVersions = new ArrayList<>();

    /** Dos preguntas del mago en el banco: la correcta de "Pregunta N" es la opcion N. */
    @BeforeEach
    void aWizardQuizWithTwoQuestions() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        for (int i = 0; i < TOTAL; i++) {
            final Instant now = Instant.now();
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
            item.addVersion(STATEMENT + i, ItemType.MULTIPLE_CHOICE, PAYLOAD.replace(" ", ""),
                    "{\"correct_index\":" + i + "}", now);
            final ItemEntity saved = items.save(item);
            bankItems.add(saved.getId());
            bankVersions.add(saved.getLatestVersion().getId());
        }
        challenge = UUID.randomUUID();
        mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON).content("""
                        {"challenge_id": "%s", "quiz_mode": "WIZARD",
                         "items": [{"item_version_id": %d, "order": 1, "points": 50.00},
                                   {"item_version_id": %d, "order": 2, "points": 50.00}]}
                        """.formatted(challenge, bankVersions.get(0), bankVersions.get(1))))
                .andExpect(status().isCreated());
        attempt = UUID.randomUUID();
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\": \"" + attempt + "\", \"theoretical_challenge_id\": \"" + challenge
                                + "\", \"student_id\": \"" + STUDENT + "\", \"correction_deadline_hours\": 72, \"closes_at\": null}"))
                .andExpect(status().isCreated());
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attempt);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attempt);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attempt);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?)", attempt.toString(), challenge.toString());
        jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
        jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
        jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        for (final Long itemId : bankItems) {
            jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE id = ? OR source_item_id = ?)", itemId, itemId);
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C): con el intento abierto, la clave de una pregunta ya confirmada no se cambia (409)")
    void aConfirmedQuestionOfAnOpenAttemptCannotHaveItsKeyChanged() throws Exception {
        final Current first = current();
        confirm(first, first.right()).andExpect(jsonPath("$.correct").value(true));
        final long copy = copyItemOf(first);

        editKey(copy, first, (first.right() + 1) % 4)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(IN_PROGRESS));

        assertThat(versionsOf(copy)).as("sin version nueva").isEqualTo(1);
        assertThat(audited(copy)).as("sin auditoria de la edicion").isZero();
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C): una errata de una pregunta ya confirmada se permite con el intento abierto")
    void anErratumOfAConfirmedQuestionIsAllowed() throws Exception {
        final Current first = current();
        confirm(first, first.right());

        edit(copyItemOf(first), first.statement() + " (corregida)", first.right())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("ERRATUM"));
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68, opcion C): la clave de una pregunta que el alumno todavia no confirmo se arregla, "
            + "y lo informado coincide con la nota")
    void aQuestionNotYetConfirmedCanHaveItsKeyFixedAndFeedbackMatchesTheGrade() throws Exception {
        final Current first = current();
        confirm(first, first.right()).andExpect(jsonPath("$.correct").value(true));
        final Current second = current();
        final int fixed = (second.right() + 2) % 4;

        editKey(copyItemOf(second), second, fixed).andExpect(status().isOk());
        confirm(second, fixed)
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.finished").value(true));

        assertThat(gradeOf()).as("las dos informadas como correctas, las dos suman").isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C): despues del cierre la clave se arregla, y repetir una confirmacion devuelve "
            + "lo que quedo en la nota")
    void afterClosureRetryingAConfirmationReturnsWhatTheGradeSays() throws Exception {
        final Current first = current();
        confirm(first, first.right());
        final Current second = current();
        confirm(second, second.right()).andExpect(jsonPath("$.finished").value(true));
        final long copy = copyItemOf(first);

        editKey(copy, first, (first.right() + 1) % 4).andExpect(status().isOk());

        confirm(first, first.right()).andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));
        assertThat(gradeOf()).as("la nota no se recalcula").isEqualByComparingTo("100.00");
    }

    /**
     * La pregunta actual del mago.
     *
     * @param version   la version que ve el alumno
     * @param statement su enunciado
     * @param right     la opcion correcta segun el banco
     */
    private record Current(long version, String statement, int right) {
    }

    private Current current() throws Exception {
        final JsonNode body = mapper.readTree(mvc.perform(asStudent(get(BASE + "/attempts/" + attempt + "/wizard/current")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        final String statement = body.at("/question/statement").asString();
        return new Current(body.at("/question/item_version_id").asLong(), statement,
                Integer.parseInt(statement.substring(STATEMENT.length())));
    }

    private ResultActions confirm(final Current question, final int index) throws Exception {
        return mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/wizard/answers"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"item_version_id\": " + question.version() + ", \"response\": {\"selected_index\": "
                        + index + "}}"));
    }

    private ResultActions editKey(final long copy, final Current question, final int correct) throws Exception {
        return edit(copy, question.statement(), correct);
    }

    private ResultActions edit(final long copy, final String statement, final int correct) throws Exception {
        return mvc.perform(asTeacher(put(BASE + "/items/" + copy)).contentType(MediaType.APPLICATION_JSON)
                .content(ConfirmedEdits.confirmed("""
                        {"type": "MULTIPLE_CHOICE", "statement": "%s", "payload": %s,
                         "criterion": {"correct_index": %d}}
                        """.formatted(statement, PAYLOAD, correct))));
    }

    private long copyItemOf(final Current question) {
        return jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class,
                question.version());
    }

    private int versionsOf(final long itemId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class, itemId);
    }

    private int audited(final long itemId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_audit WHERE item_id = ? AND operation = 'UPDATE'",
                Integer.class, itemId);
    }

    private BigDecimal gradeOf() {
        return jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?", BigDecimal.class, attempt);
    }

    private MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}

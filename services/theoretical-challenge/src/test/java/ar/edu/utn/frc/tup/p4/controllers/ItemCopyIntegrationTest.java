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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU50 - CI-72 de punta a punta sobre H2: dos comisiones componen con la misma
 * pregunta del banco, una arregla la clave de su copia y la otra no se entera.
 */
@SpringBootTest
class ItemCopyIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "3a098ead-e10f-575e-878e-cb668e98c35d";
    private static final String OTHER_TEACHER = "2b0f6758-ff46-5703-b517-8d60ff7fbf25";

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
    private UUID challengeA;
    private UUID challengeB;
    private UUID attemptB;

    @BeforeEach
    void aBankQuestionUsedByTwoCommissions() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        bankItemId = saved.getId();
        bankVersionId = saved.getLatestVersion().getId();
        challengeA = UUID.randomUUID();
        challengeB = UUID.randomUUID();
        attemptB = UUID.randomUUID();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attemptB);
        jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attemptB);
        jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attemptB);
        jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key IN (?, ?, ?)",
                attemptB.toString(), challengeA.toString(), challengeB.toString());
        for (final UUID challenge : new UUID[] {challengeA, challengeB}) {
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
    @DisplayName("HU50 escenario 1 y CA2 (CI-72): el profesor de A arregla la clave y la entrega de B conserva su nota")
    void fixingTheKeyInOneCommissionDoesNotMoveTheOtherOnesGrades() throws Exception {
        final UUID contentA = compose(challengeA);
        final UUID contentB = compose(challengeB);
        final long copyInA = ComposedCopies.versionIn(jdbc, contentA, bankVersionId);
        final long copyInB = ComposedCopies.versionIn(jdbc, contentB, bankVersionId);
        assertThat(copyInA).as("CA1: dos copias distintas").isNotEqualTo(copyInB);

        submitTrueOn(copyInB);
        final BigDecimal gradeOfB = gradeOf(attemptB);
        assertThat(gradeOfB).isEqualByComparingTo("100.00");

        // El profesor de A arregla la clave de su copia: Java tambien se compila a nativo.
        final long copyItemOfA = itemOf(copyInA);
        mvc.perform(asTeacher(put(BASE + "/items/" + copyItemOfA)).contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed("""
                                {"type": "TRUE_FALSE", "statement": "Java compila a bytecode",
                                 "payload": {}, "criterion": {"correct_value": false}}
                                """)))
                .andExpect(status().isOk());

        assertThat(gradeOf(attemptB)).as("la nota de B no se recalcula").isEqualByComparingTo(gradeOfB);
        assertThat(criterionInContent(contentB)).as("la copia de B no cambia")
                .isEqualTo(mapper.readTree("{\"correct_value\":true}"));
        mvc.perform(asTeacher(get(BASE + "/items/" + bankItemId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_versions").value(1))
                .andExpect(jsonPath("$.criterion.correct_value").value(true));
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72): Mi banco muestra la pregunta una sola vez, usada en 2 cuestionarios, y dice cuales son")
    void theBankShowsWhereEachQuestionWasCopied() throws Exception {
        final UUID contentA = compose(challengeA);
        final UUID contentB = compose(challengeB);

        mvc.perform(asTeacher(get(BASE + "/items")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].item_id").value(bankItemId))
                .andExpect(jsonPath("$.content[0].used_in_contents").value(2))
                .andExpect(jsonPath("$.total_elements").value(1));

        mvc.perform(asTeacher(get(BASE + "/items/" + bankItemId + "/contents")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].content_id", containsInAnyOrder(contentA.toString(), contentB.toString())))
                .andExpect(jsonPath("$[*].challenge_id",
                        containsInAnyOrder(challengeA.toString(), challengeB.toString())))
                .andExpect(jsonPath("$[0].copied_version_id").value(bankVersionId));
    }

    @Test
    @DisplayName("HU50 #4820 (CI-72, D8): los usos de una pregunta son solo de su dueno, y la copia no es del banco: 404")
    void theUsagesFollowTheBankRules() throws Exception {
        final UUID contentA = compose(challengeA);
        final long copyItemOfA = itemOf(ComposedCopies.versionIn(jdbc, contentA, bankVersionId));

        mvc.perform(asTeacher(get(BASE + "/items/" + copyItemOfA + "/contents")))
                .andExpect(status().isNotFound());
        mvc.perform(asUser(get(BASE + "/items/" + bankItemId + "/contents"), OTHER_TEACHER, "PROFESSOR"))
                .andExpect(status().isNotFound());
        mvc.perform(asUser(get(BASE + "/items/" + bankItemId + "/contents"), STUDENT, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU50 (CI-72): DELETE de una copia responde 409 y la copia se sigue pudiendo arreglar con PUT")
    void aCopyCannotBeDeletedAndStaysEditable() throws Exception {
        final UUID contentA = compose(challengeA);
        final long copyItemOfA = itemOf(ComposedCopies.versionIn(jdbc, contentA, bankVersionId));

        mvc.perform(asTeacher(delete(BASE + "/items/" + copyItemOfA)))
                .andExpect(status().isConflict());
        mvc.perform(asTeacher(put(BASE + "/items/" + copyItemOfA)).contentType(MediaType.APPLICATION_JSON)
                        .content(ConfirmedEdits.confirmed("""
                                {"type": "TRUE_FALSE", "statement": "Java compila a bytecode",
                                 "payload": {}, "criterion": {"correct_value": false}}
                                """)))
                .andExpect(status().isOk());
        mvc.perform(asTeacher(get(BASE + "/items/" + bankItemId + "/contents")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].copy_item_id").value(copyItemOfA));
    }

    private UUID compose(final UUID challengeId) throws Exception {
        final String response = mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challenge_id": "%s",
                                 "items": [{"item_version_id": %d, "order": 1, "points": 100.00}]}
                                """.formatted(challengeId, bankVersionId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(response).path("content_id").asText());
    }

    private void submitTrueOn(final long composedVersionId) throws Exception {
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attemptB, challengeB, STUDENT)))
                .andExpect(status().isCreated());
        mvc.perform(asUser(get(BASE + "/attempts/" + attemptB + "/student-view"), STUDENT, "STUDENT"))
                .andExpect(status().isOk());
        mvc.perform(asUser(put(BASE + "/attempts/" + attemptB + "/draft"), STUDENT, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"answers": [{"item_version_id": %d, "response": {"value": true}}]}
                                """.formatted(composedVersionId)))
                .andExpect(status().isOk());
        mvc.perform(asUser(post(BASE + "/attempts/" + attemptB + "/submit"), STUDENT, "STUDENT"))
                .andExpect(status().isOk());
    }

    private BigDecimal gradeOf(final UUID attemptId) {
        return jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attemptId);
    }

    private long itemOf(final long versionId) {
        return jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class, versionId);
    }

    private JsonNode criterionInContent(final UUID contentId) throws Exception {
        final String view = mvc.perform(asTeacher(get(BASE + "/contents/" + contentId + "/teacher-view")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(view).path("questions").get(0).path("criterion");
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return asUser(request, teacher, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder request,
                                                        final String userId, final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, userId).header(IdentityHeaders.USER_ROLES, role);
    }
}

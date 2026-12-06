package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU69 CA1-CA5: prueba de integracion del flujo completo de opcion multiple con pesos
 * positivos y negativos, visualizacion de multipleAnswers y calificacion recortada.
 */
@SpringBootTest
class MultipleChoiceMultipleAnswersIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private UUID challengeId;
    private UUID attemptId;
    private Long versionId;
    private Long itemId;

    @BeforeEach
    void setupChallengeWithMultipleAnswersQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        final String teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        final String payload = "{\"options\": [\"Opcion A\", \"Opcion B\", \"Opcion C\", \"Opcion D\"]}";
        final String criterion = "{\"weights\": [50, 50, -100, -100]}";
        item.addVersion("Seleccione las dos correctas", ItemType.MULTIPLE_CHOICE, payload, criterion, now);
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
        ComposedCopies.deleteCopiesOf(jdbc, itemId);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
        jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
    }

    @Test
    @DisplayName("HU69 / Plan B: student-view expone multiple_answers true y no expone weights")
    void studentView_exposesMultipleAnswersWithoutWeights() throws Exception {
        startAttempt();

        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].item_version_id").value(versionId))
                .andExpect(jsonPath("$.questions[0].payload.multiple_answers").value(true))
                .andExpect(jsonPath("$.questions[0].payload.weights").doesNotExist())
                .andExpect(jsonPath("$.questions[0].criterion").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"selected_indexes", "selectedIndexes"})
    @DisplayName("HU69 / Plan B: ambas entradas se guardan en snake_case y las dos correctas obtienen 100%")
    void student_selectsBothCorrectOptions_scoresFullPoints(final String responseField) throws Exception {
        startAttempt();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

        mvc.perform(asStudent(put(BASE + "/attempts/" + attemptId + "/draft"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"answers":[{"item_version_id":%s,"response":{"%s":[0,1]}}]}
                        """.formatted(versionId, responseField))).andExpect(status().isOk());
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.answers[0].response.selected_indexes[1]").value(1))
                .andExpect(jsonPath("$.draft.answers[0].response.selectedIndexes").doesNotExist());

        // Entrega y califica
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(100.00));
    }

    @Test
    @DisplayName("HU69 Escenario 2: marcar una correcta y una que resta da 0 puntos")
    void student_selectsCorrectAndNegativeOption_scoresZero() throws Exception {
        startAttempt();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

        // Guarda borrador con selectedIndexes [0, 2] (50% y -100%)
        mvc.perform(saveDraft("[0, 2]")).andExpect(status().isOk());

        // Entrega y califica
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(0.00));
    }

    @Test
    @DisplayName("HU69: marcar una sola correcta da el porcentaje proporcional (50%)")
    void student_selectsSingleCorrectOption_scoresHalfPoints() throws Exception {
        startAttempt();
        mvc.perform(asStudent(get(BASE + "/attempts/" + attemptId + "/student-view"))).andExpect(status().isOk());

        // Guarda borrador con selectedIndexes [0] (50%)
        mvc.perform(saveDraft("[0]")).andExpect(status().isOk());

        // Entrega y califica
        mvc.perform(asStudent(post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true))
                .andExpect(jsonPath("$.grade").value(50.00));
    }

    private void startAttempt() throws Exception {
        mvc.perform(asEngine(post(BASE + "/attempts"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                        """.formatted(attemptId, challengeId, STUDENT)))
                .andExpect(status().isCreated());
    }

    private MockHttpServletRequestBuilder saveDraft(final String selectedIndexesJson) {
        return asStudent(put(BASE + "/attempts/" + attemptId + "/draft"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"answers": [{"item_version_id": %s, "response": {"selected_indexes": %s}}]}
                        """.formatted(versionId, selectedIndexesJson));
    }

    private static MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(request.header(IdentityHeaders.PRINCIPAL_TYPE,
                IdentityHeaders.PRINCIPAL_TYPE_SERVICE).header(IdentityHeaders.SERVICE_ID, ENGINE)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST));
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

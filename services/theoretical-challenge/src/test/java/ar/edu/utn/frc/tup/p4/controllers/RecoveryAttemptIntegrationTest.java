package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU17: Reintento sin tope para el desafio de recuperacion de vida.
 *
 * <p>RF-REC-04 y RF-REC-06: el alumno puede reintentar sin tope el desafio de recuperacion.
 * El limite de RF-DES-07 no aplica. Cada intento posee su propio deliveryId, su borrador
 * y su correccion independiente (CI-44).</p>
 */
@SpringBootTest
class RecoveryAttemptIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final String STUDENT = "3f2b8c1e-6d4a-4b7e-9a15-2c8e0f7d1a42";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ContentComposer composer;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private OutboxEventRepository outbox;

    private MockMvc mvc;
    private String teacher;
    private UUID challengeId;
    private Long versionId;
    private final List<Long> createdItemIds = new ArrayList<>();
    private final List<UUID> createdAttempts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved = items.save(item);
        createdItemIds.add(saved.getId());
        final Long bankVersionId = saved.getLatestVersion().getId();
        challengeId = UUID.randomUUID();
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(bankVersionId, 1, new BigDecimal("100.00"))))).contentId();
        // HU50: el alumno ve y responde la copia del contenido, no la version del banco.
        versionId = ComposedCopies.versionIn(jdbc, contentId, bankVersionId);
    }

    @AfterEach
    void cleanUp() {
        for (final UUID attId : createdAttempts) {
            jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                    + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attId);
            jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attId);
            jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attId);
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", attId.toString());
        }
        if (challengeId != null) {
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challengeId.toString());
            jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challengeId);
            jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challengeId);
            jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challengeId);
        }
        for (final Long id : createdItemIds) {
            ComposedCopies.deleteCopiesOf(jdbc, id);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", id);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", id);
        }
        createdItemIds.clear();
        createdAttempts.clear();
    }

    @Test
    @DisplayName("HU17 #4743 - CA1: abrir un intento no se rechaza por la cantidad de intentos previos del alumno")
    void openAttemptIsNotRejectedByPreviousAttemptsCount() throws Exception {
        for (int i = 0; i < 5; i++) {
            final UUID attemptId = UUID.randomUUID();
            createdAttempts.add(attemptId);
            start(attemptId, challengeId, STUDENT)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.attempt_id").value(attemptId.toString()))
                    .andExpect(jsonPath("$.status").value("STARTED"));
        }
    }

    @Test
    @DisplayName("HU17 #4744 - CA2: diez intentos del mismo alumno y contenido, con distinto attemptId, dan diez evaluaciones")
    void tenAttemptsYieldTenIndependentEvaluations() throws Exception {
        for (int i = 0; i < 10; i++) {
            final UUID attemptId = UUID.randomUUID();
            createdAttempts.add(attemptId);
            start(attemptId, challengeId, STUDENT)
                    .andExpect(status().isCreated());
            mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.submitted").value(true));
        }

        final Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.evaluation WHERE content_id = "
                        + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)",
                Integer.class, challengeId);
        assertEquals(10, count, "Deben existir exactamente 10 evaluaciones para los 10 intentos");
    }

    @Test
    @DisplayName("HU17 #4745 - CA3 y Escenario 2: la nota del intento 1 no cambia despues de corregir el 2")
    void gradeOfFirstAttemptDoesNotChangeAfterCorrectingSecondAttempt() throws Exception {
        // Intento 1: se abre, se lee la vista de preguntas, se entrega con respuesta incorrecta, nota = 0
        final UUID attempt1 = UUID.randomUUID();
        createdAttempts.add(attempt1);
        start(attempt1, challengeId, STUDENT).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, put(BASE + "/attempts/" + attempt1 + "/draft")
                .contentType(MediaType.APPLICATION_JSON).content("""
                {"answers": [{"item_version_id": %s, "response": {"value": false}}]}
                """.formatted(versionId)))).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attempt1 + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(0.00));

        // Intento 2: se abre, se lee la vista de preguntas, se responde correctamente, nota = 100
        final UUID attempt2 = UUID.randomUUID();
        createdAttempts.add(attempt2);
        start(attempt2, challengeId, STUDENT).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt2 + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, put(BASE + "/attempts/" + attempt2 + "/draft")
                .contentType(MediaType.APPLICATION_JSON).content("""
                {"answers": [{"item_version_id": %s, "response": {"value": true}}]}
                """.formatted(versionId)))).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attempt2 + "/submit")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(100.00));

        // Verificar intento 2 con nota 100
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt2 + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(100.00));

        // CA3: Verificar que el intento 1 sigue con su nota original (0.00) inalterada
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/result")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value(0.00));
    }

    @Test
    @DisplayName("HU17 #4746 - Escenario 3: el borrador del intento 2 empieza vacio")
    void secondAttemptDraftStartsEmpty() throws Exception {
        // Intento 1: se abre, se lee la vista de preguntas y se guarda un borrador con respuestas
        final UUID attempt1 = UUID.randomUUID();
        createdAttempts.add(attempt1);
        start(attempt1, challengeId, STUDENT).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/student-view")))
                .andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, put(BASE + "/attempts/" + attempt1 + "/draft")
                .contentType(MediaType.APPLICATION_JSON).content("""
                {"answers": [{"item_version_id": %s, "response": {"value": true}}]}
                """.formatted(versionId)))).andExpect(status().isOk());

        // Comprobar que intento 1 tiene borrador
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.answers").isArray())
                .andExpect(jsonPath("$.draft.answers[0].item_version_id").value(versionId));

        // Entrega intento 1
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attempt1 + "/submit")))
                .andExpect(status().isOk());

        // Intento 2: se abre y su vista de estudiante NO hereda el borrador del intento 1
        final UUID attempt2 = UUID.randomUUID();
        createdAttempts.add(attempt2);
        start(attempt2, challengeId, STUDENT).andExpect(status().isCreated());

        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt2 + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft").doesNotExist());
    }

    @Test
    @DisplayName("HU17 CI-48: un reintento ve la version mas nueva del contenido mientras el anterior preserva la suya")
    void retrySeesNewerContentVersionWhilePreviousPreservesHistoricalOne() throws Exception {
        // Intento 1: se abre con la version inicial del contenido
        final UUID attempt1 = UUID.randomUUID();
        createdAttempts.add(attempt1);
        start(attempt1, challengeId, STUDENT).andExpect(status().isCreated());

        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].item_version_id").value(versionId));

        // El docente compone una version nueva del contenido para el mismo desafio (segunda pregunta)
        final Instant now = Instant.now();
        final ItemEntity item2 = new ItemEntity(TestOrganizations.PRIMARY, teacher, now);
        item2.addVersion("Python es interpretado", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final ItemEntity saved2 = items.save(item2);
        createdItemIds.add(saved2.getId());
        final Long newBankVersionId = saved2.getLatestVersion().getId();
        final UUID newContentId = composer.compose(TestOrganizations.PRIMARY, teacher, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(newBankVersionId, 1, new BigDecimal("100.00"))))).contentId();
        final Long newVersionId = ComposedCopies.versionIn(jdbc, newContentId, newBankVersionId);

        // Intento 2: se abre y el alumno ve la version mas nueva (CI-48)
        final UUID attempt2 = UUID.randomUUID();
        createdAttempts.add(attempt2);
        start(attempt2, challengeId, STUDENT).andExpect(status().isCreated());

        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt2 + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].item_version_id").value(newVersionId));

        // El intento 1 sigue atado a su version historica original
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/student-view")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].item_version_id").value(versionId));
    }

    @Test
    @DisplayName("HU17: los intentos de recuperacion son privados del alumno dueno (otro alumno recibe 403)")
    void previousAttemptsArePrivateToTheOwnerStudent() throws Exception {
        final UUID attemptId = UUID.randomUUID();
        createdAttempts.add(attemptId);
        start(attemptId, challengeId, STUDENT).andExpect(status().isCreated());

        // El dueno puede consultar su vista
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isOk());

        // Otro alumno intenta espiar el intento: 403
        final String anotherStudent = "9b1d4e7a-0c35-4f68-8e2a-7a6c5d3b9f99";
        mvc.perform(asStudent(anotherStudent, get(BASE + "/attempts/" + attemptId + "/student-view")))
                .andExpect(status().isForbidden());

        // Entregamos el intento
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attemptId + "/submit")))
                .andExpect(status().isOk());

        // El dueno ve su resultado
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isOk());

        // Otro alumno intenta ver el resultado ajeno: 403
        mvc.perform(asStudent(anotherStudent, get(BASE + "/attempts/" + attemptId + "/result")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU17 CI-44: cada intento entregado emite sus eventos independientes en outbox")
    void eachAttemptEmitsItsOwnIndependentOutboxEvents() throws Exception {
        final UUID attempt1 = UUID.randomUUID();
        createdAttempts.add(attempt1);
        start(attempt1, challengeId, STUDENT).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt1 + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attempt1 + "/submit"))).andExpect(status().isOk());

        final UUID attempt2 = UUID.randomUUID();
        createdAttempts.add(attempt2);
        start(attempt2, challengeId, STUDENT).andExpect(status().isCreated());
        mvc.perform(asStudent(STUDENT, get(BASE + "/attempts/" + attempt2 + "/student-view"))).andExpect(status().isOk());
        mvc.perform(asStudent(STUDENT, post(BASE + "/attempts/" + attempt2 + "/submit"))).andExpect(status().isOk());

        final List<OutboxEventEntity> eventsAttempt1 = outbox.findAll().stream()
                .filter(e -> attempt1.toString().equals(e.getKafkaKey())).toList();
        final List<OutboxEventEntity> eventsAttempt2 = outbox.findAll().stream()
                .filter(e -> attempt2.toString().equals(e.getKafkaKey())).toList();

        assertEquals(2, eventsAttempt1.size(), "El intento 1 debe tener ATTEMPT_FINALIZED y CHALLENGE_CORRECTED");
        assertEquals(2, eventsAttempt2.size(), "El intento 2 debe tener ATTEMPT_FINALIZED y CHALLENGE_CORRECTED");
    }

    private ResultActions start(final UUID attempt, final UUID challenge, final String student) throws Exception {
        return mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, ENGINE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                        """.formatted(attempt, challenge, student)));
    }

    private static MockHttpServletRequestBuilder asStudent(final String id, final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, id)
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}

package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentReader;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * HU47 y HU65: el borrador del intento que abrio el motor, con transacciones reales y sin
 * transaccion envolvente del test. El intento existe desde {@code POST /attempts}; la primera
 * lectura fija las versiones presentadas y recien ahi se puede guardar.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:drafts;DB_CLOSE_ON_EXIT=FALSE;INIT=CREATE SCHEMA IF NOT EXISTS teoricos",
        "app.paths.attempts=/custom/attempts"})
class DraftIntegrationTest {
    @Autowired private DraftService service;
    @Autowired private ContentReader reader;
    @Autowired private EvaluationService closure;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private JsonMapper mapper;
    @Autowired private WebApplicationContext context;
    @Autowired private jakarta.persistence.EntityManager entityManager;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoSpyBean private DraftAttemptRepository drafts;
    @MockitoBean private Clock clock;
    private final Instant now = Instant.parse("2026-09-22T12:00:00Z");
    private final Instant deadline = now.plusSeconds(60);
    private UUID contentId;
    private UUID deliveryId;
    private Long versionId;
    private Long latestId;

    /** H-06: el payload de un Cloze como lo guarda el alta: sin el subtipo de los huecos. */
    private static final String CLOZE_PAYLOAD = "{\"text\":\"a ___ b ___ c ___\",\"blanks\":["
            + "{\"payload\":{\"options\":[\"A\",\"B\",\"C\"]}},{\"payload\":{}},{\"payload\":{}}]}";

    /** H-06: la clave de ese Cloze; el subtipo de cada hueco esta aca. */
    private static final String CLOZE_KEY = "{\"total_points\":100,\"blanks\":["
            + "{\"type\":\"MULTIPLE_CHOICE\",\"points\":50,\"criterion\":{\"correct_index\":1}},"
            + "{\"type\":\"TRUE_FALSE\",\"points\":25,\"criterion\":{\"correct\":true}},"
            + "{\"type\":\"SHORT_ANSWER\",\"points\":25,\"criterion\":{\"answers\":[\"JVM\"]}}]}";

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(now);
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "teacher", now);
        item.addVersion("Original", ItemType.OPEN_ANSWER,
                "{\"nested\":[{\"criterion\":true,\"criterio\":true,\"text\":\"visible\"}]}", "true", now);
        item.addVersion("Nueva", ItemType.OPEN_ANSWER, "{}", "false", now);
        item = items.saveAndFlush(item);
        versionId = item.getVersions().getFirst().getId();
        latestId = item.getLatestVersion().getId();
        contentId = UUID.randomUUID();
        ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "teacher", now);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(item.getVersions().getFirst(), 1, new BigDecimal("100.00"));
        contents.saveAndFlush(content);
        deliveryId = openAttempt("998605b2-03b8-55be-9660-4c31263fc771");
    }

    @AfterEach
    void cleanup() {
        reset(drafts);
        jdbc.update("DELETE FROM teoricos.evaluation_item");
        jdbc.update("DELETE FROM teoricos.evaluation");
        jdbc.update("DELETE FROM teoricos.draft_attempt");
        jdbc.update("DELETE FROM teoricos.content_items");
        jdbc.update("DELETE FROM teoricos.contents");
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    void ci53ReadsExactVersionAndNeverSerializesCriterion() {
        var view = view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        assertEquals(versionId, view.questions().getFirst().itemVersionId());
        assertEquals("Original", view.questions().getFirst().statement());
        assertFalse(mapper.writeValueAsString(view).contains("criterion"));
        assertFalse(mapper.writeValueAsString(view).contains("criterio"));
        assertNull(view.draft());
        assertEquals("true", reader.teacher("teacher", contentId).questions().getFirst().criterion().toString());
        assertEquals("[" + versionId + "]", drafts.findByDeliveryId(deliveryId).orElseThrow().getPresentedVersions());
    }

    @Test
    void savesRecoversAndReplacesOneDraftWithVersionAndInstant() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        assertEquals(now, save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "first")).savedAt());
        when(clock.instant()).thenReturn(now.plusSeconds(1));
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "second"));
        var view = view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        assertEquals(1, drafts.count());
        assertEquals(versionId, view.draft().answers().getFirst().itemVersionId());
        assertEquals("second", view.draft().answers().getFirst().response().asText());
        assertEquals(now.plusSeconds(1), view.draft().savedAt());
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, new SaveDraftRequest(List.of()));
        assertTrue(view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().isEmpty());
    }

    @Test
    void theStoredDraftUsesTheSameSnakeCaseShapeAsTheWire() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "first"));

        final String stored = drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers();
        assertTrue(stored.contains("\"item_version_id\":" + versionId));
        assertFalse(stored.contains("itemVersionId"));
    }

    @Test
    void aCanonicalSnakeCaseDraftIsRead() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        final DraftAttemptEntity draft = drafts.findByDeliveryId(deliveryId).orElseThrow();
        draft.saveAnswers("[{\"item_version_id\":" + versionId + ",\"response\":\"old\"}]", now);
        drafts.saveAndFlush(draft);

        final var answer = view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().getFirst();
        assertEquals(versionId, answer.itemVersionId());
        assertEquals("old", answer.response().asText());
    }

    @Test
    void planBNormalizesNestedResponsesBeforeSavingAndCopiesThemToTheSnapshot() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        // H-06: un Cloze como lo guarda el alta. El payload no trae el subtipo de los huecos; vive en la clave.
        jdbc.update("UPDATE teoricos.item_versions SET type = 'CLOZE', payload = ? FORMAT JSON, criterion = ? FORMAT JSON WHERE id = ?",
                CLOZE_PAYLOAD, CLOZE_KEY, versionId);
        final var response = mapper.readTree("""
                {"blanks":[{"index":0,"response":{"selectedIndex":1}},
                           {"index":1,"response":{"value":true}},
                           {"index":2,"response":{"answer":"JVM"}}]}
                """);
        final var sent = response.deepCopy();
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(versionId, response))));

        final String stored = drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers();
        final var storedAnswer = mapper.readTree(stored).get(0);
        assertEquals(versionId.longValue(), storedAnswer.path("item_version_id").asLong());
        assertEquals(mapper.readTree("""
                {"blanks":[{"index":0,"response":{"selected_index":1}},
                           {"index":1,"response":{"value":true}},
                           {"index":2,"response":{"answer":"JVM"}}]}
                """), storedAnswer.path("response"));
        // Ni selectedIndex ni selectedIndexes sin normalizar, en cualquier nivel.
        assertFalse(stored.contains("selectedIndex"));
        // La respuesta que llego no se muta: la normalizacion trabaja sobre una copia.
        assertEquals(sent, response);
        assertEquals(storedAnswer.path("response"), view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().getFirst().response());

        close();
        assertEquals(stored, evaluations.findByDeliveryId(deliveryId).orElseThrow().getAnswersSnapshot());
    }

    @Test
    void planBRejectsCollidingResponseKeysWithoutReplacingThePreviousDraft() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "original"));
        final String before = drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers();
        final var response = mapper.readTree("""
                {"gaps":[{"selectedIndex":0,"selected_index":1}]}
                """);
        assertRejected(HttpStatus.BAD_REQUEST, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, new SaveDraftRequest(List.of(
                new StudentContentResponse.Answer(versionId, response)))));
        assertEquals(before, drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers());
    }

    @Test
    void refusesSavingBeforeReadingTheQuestions() {
        final ResponseStatusException refused = assertRejected(HttpStatus.CONFLICT,
                () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "x")));
        assertTrue(refused.getReason().contains("leer las preguntas"));
        assertNull(drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers());
    }

    @Test
    void refusesAContentVersionThatWasNotPresented() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        var draft = drafts.findByDeliveryId(deliveryId).orElseThrow();
        draft.present("[]");
        drafts.saveAndFlush(draft);
        assertRejected(HttpStatus.BAD_REQUEST, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "x")));
        assertRejected(HttpStatus.CONFLICT, () -> view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId));
        assertNull(drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers());
    }

    @Test
    void rejectsUnknownForeignRepeatedAndNullVersionsWithoutChangingPreviousDraft() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "original"));
        String before = drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers();
        for (Long invalid : List.of(latestId, Long.MAX_VALUE)) {
            assertThrows(ResponseStatusException.class, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(invalid, "x")));
        }
        var answer = answers(versionId, "duplicate").answers().getFirst();
        assertThrows(ResponseStatusException.class, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, new SaveDraftRequest(List.of(answer, answer))));
        assertThrows(ResponseStatusException.class, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(null, "x")));
        assertThrows(ResponseStatusException.class, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, new SaveDraftRequest(null)));
        assertEquals(before, drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers());
        assertEquals(now, drafts.findByDeliveryId(deliveryId).orElseThrow().getUpdatedAt());
    }

    @Test
    void rejectsAnAnswerLongerThanTheLimit() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        final String huge = "x".repeat(6000);
        final ResponseStatusException refused = assertRejected(HttpStatus.BAD_REQUEST,
                () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, huge)));
        assertTrue(refused.getReason().contains("5000"));
        assertNull(drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers());
    }

    @Test
    void h23RejectsAtExactDeadlineAndAfterWithoutTolerance() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        when(clock.instant()).thenReturn(deadline.minusNanos(1_000));
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "before"));
        for (Instant expired : List.of(deadline, deadline.plusSeconds(1))) {
            when(clock.instant()).thenReturn(expired);
            assertRejected(HttpStatus.CONFLICT, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "late")));
        }
        assertEquals("before", view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().getFirst().response().asText());
    }

    @Test
    void isolatesStudentsAndAttempts() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "private"));
        assertRejected(HttpStatus.FORBIDDEN, () -> view("9ceb81a6-19b8-5886-a2ba-0560cb576976", deliveryId));
        assertRejected(HttpStatus.FORBIDDEN, () -> save("9ceb81a6-19b8-5886-a2ba-0560cb576976", deliveryId, answers(versionId, "x")));
        assertRejected(HttpStatus.NOT_FOUND, () -> save("998605b2-03b8-55be-9660-4c31263fc771", UUID.randomUUID(), answers(versionId, "x")));
        final UUID nextAttempt = openAttempt("998605b2-03b8-55be-9660-4c31263fc771");
        assertNull(view("998605b2-03b8-55be-9660-4c31263fc771", nextAttempt).draft());
        assertEquals("private", view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().getFirst().response().asText());
    }

    @Test
    void hu16ClosureFreezesSnapshotAndRejectsNewSaves() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "final"));
        close();
        assertTrue(drafts.findByDeliveryId(deliveryId).orElseThrow().isClosed());
        assertRejected(HttpStatus.CONFLICT, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "late")));
        assertTrue(evaluations.findByDeliveryId(deliveryId).orElseThrow().getAnswersSnapshot().contains("final"));
        assertEquals(now, view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().savedAt());
    }

    @Test
    void closureBeforeAnyReadRejectsSaves() {
        close();
        final ResponseStatusException refused = assertRejected(HttpStatus.CONFLICT,
                () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "late")));
        assertTrue(refused.getReason().contains("cerrada"));
    }

    @Test
    void hu16PresentationWithoutAnswersClosesWithoutCorrection() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        close();
        assertEquals("NO_ANSWERS", String.valueOf(evaluations.findByDeliveryId(deliveryId).orElseThrow().getStatus()));
        assertRejected(HttpStatus.CONFLICT, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "late")));
    }

    @Test
    void rollbackRestoresPreviousAnswersAfterFailureFollowingFlush() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "original"));
        doAnswer(invocation -> {
            entityManager.flush();
            throw new IllegalStateException("fallo posterior al flush");
        }).when(drafts).saveAndFlush(any());
        assertThrows(IllegalStateException.class, () -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "replace")));
        reset(drafts);
        assertEquals("original", view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().getFirst().response().asText());
    }

    @Test
    void httpUsesConfiguredPathAndRequiresTheAttemptOwner() throws Exception {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String path = "/custom/attempts/" + deliveryId + "/draft";
        String body = mapper.writeValueAsString(answers(versionId, "partial"));
        mvc.perform(put(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for (String role : List.of("PROFESSOR", "ADMIN")) {
            mvc.perform(put(path).header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganizations.PRIMARY_HEADER).header("X-User-Id", "998605b2-03b8-55be-9660-4c31263fc771")
                    .header("X-User-Roles", role)
                    .contentType("application/json").content(body)).andExpect(status().isForbidden());
        }
        mvc.perform(put(path).header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganizations.PRIMARY_HEADER).header("X-User-Id", "9ceb81a6-19b8-5886-a2ba-0560cb576976")
                .header("X-User-Roles", "STUDENT")
                .contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put(path).header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganizations.PRIMARY_HEADER).header("X-User-Id", "998605b2-03b8-55be-9660-4c31263fc771")
                .header("X-User-Roles", "STUDENT")
                .contentType("application/json").content(body)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.saved_at").value(now.toString()));
    }

    @Test
    void studentDraftAlsoRemovesCriterionRecursivelyWithoutMutatingPersistence() {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        // La validacion de forma ya no deja guardar claves ajenas: se siembra un borrador viejo directo en la base.
        final DraftAttemptEntity draft = drafts.findByDeliveryId(deliveryId).orElseThrow();
        draft.saveAnswers("[{\"item_version_id\":" + versionId
                + ",\"response\":{\"criterion\":true,\"nested\":[{\"criterio\":false,\"criterion\":true,\"answer\":1}]}}]", now);
        drafts.saveAndFlush(draft);
        String json = mapper.writeValueAsString(view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId));
        assertFalse(json.contains("criterion"));
        assertFalse(json.contains("criterio"));
        assertTrue(drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers().contains("criterion"));
    }

    @Test
    void h23ChecksClockAfterWaitingForTheAttemptLock() throws Exception {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var future = transactions.execute(status -> {
                drafts.lockByDeliveryId(deliveryId).orElseThrow();
                var pending = executor.submit(() -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "late")));
                assertThrows(java.util.concurrent.TimeoutException.class,
                        () -> pending.get(200, java.util.concurrent.TimeUnit.MILLISECONDS));
                when(clock.instant()).thenReturn(deadline);
                return pending;
            });
            var error = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> future.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(HttpStatus.CONFLICT, ((ResponseStatusException) error.getCause()).getStatusCode());
            assertNull(drafts.findByDeliveryId(deliveryId).orElseThrow().getAnswers());
        }
    }

    @Test
    void concurrentSaveWaitsForTheClosureAndCannotOverwriteItsSnapshot() throws Exception {
        view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId);
        save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "frozen"));
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var future = transactions.execute(status -> {
                close();
                var pending = executor.submit(() -> save("998605b2-03b8-55be-9660-4c31263fc771", deliveryId, answers(versionId, "late")));
                assertThrows(java.util.concurrent.TimeoutException.class,
                        () -> pending.get(100, java.util.concurrent.TimeUnit.MILLISECONDS));
                return pending;
            });
            var error = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> future.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(HttpStatus.CONFLICT, ((ResponseStatusException) error.getCause()).getStatusCode());
            assertEquals("frozen", view("998605b2-03b8-55be-9660-4c31263fc771", deliveryId).draft().answers().getFirst().response().asText());
            assertTrue(evaluations.findByDeliveryId(deliveryId).orElseThrow().getAnswersSnapshot().contains("frozen"));
        }
    }

    private static ResponseStatusException assertRejected(final HttpStatus status,
                                                          final org.junit.jupiter.api.function.Executable call) {
        final ResponseStatusException refused = assertThrows(ResponseStatusException.class, call);
        assertEquals(status, refused.getStatusCode());
        return refused;
    }

    /** Lo que hace {@code POST /attempts} del motor: el intento nace con su alumno y su plazo. */
    private UUID openAttempt(final String studentId) {
        final UUID attemptId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attemptId).contentId(contentId)
                .studentId(studentId).closesAt(deadline).createdAt(now).updatedAt(now).build());
        return attemptId;
    }

    private StudentContentResponse view(final String studentId, final UUID attemptId) {
        return reader.studentView(studentId, attemptId);
    }

    private ar.edu.utn.frc.tup.p4.dtos.contents.DraftSavedResponse save(final String studentId, final UUID attemptId,
                                                                      final SaveDraftRequest request) {
        return service.save(studentId, attemptId, request);
    }

    private SaveDraftRequest answers(final Long version, final String value) {
        return new SaveDraftRequest(List.of(new StudentContentResponse.Answer(version, mapper.valueToTree(value))));
    }

    private void close() {
        closure.dispatch(new ClosureDispatchRequest(deliveryId, null, new ContentBindingDto(contentId, 1)));
    }
}

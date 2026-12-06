package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ManualCorrectionService;
import ar.edu.utn.frc.tup.p4.services.CorrectionEventWriter;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.prepost.PreAuthorize;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CI-75 / HU34 / HU56: listado de notas asentadas sin identidad ni tiempos de la entrega. */
@SpringBootTest
@Transactional
class SettledCorrectionsIntegrationTest {

    private static final String PATH = "/api/theoretical-challenge/corrections/settled";
    private static final String BULK_PATH = "/api/theoretical-challenge/corrections/bulk";
    private static final String TEACHER = "5e771ed0-0000-4000-8000-000000000a01";
    private static final BigDecimal POINTS = new BigDecimal("100.00");

    @Autowired private WebApplicationContext context;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private JsonMapper mapper;
    @Autowired private EntityManager entityManager;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private CorrectionHistoryRepository history;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /**
     * Los casos sin transaccion hacen commit real porque el lote usa una transaccion por respuesta. Esas filas
     * quedan en una base que comparte el resto de la suite y le rompen la limpieza (por ejemplo, grade_rectification
     * referencia a evaluation). Los casos transaccionales se revierten solos y no pasan por aca.
     *
     * @throws Exception si falla el borrado
     */
    @AfterEach
    void removeCommittedRows() throws Exception {
        if (!TestTransaction.isActive()) {
            wipeCommittedRows(List.of("correction_history", "manual_correction", "outbox_event", "grade_rectification",
                    "evaluation_revision", "recalculation", "evaluation_item", "evaluation", "draft_attempt",
                    "content_items", "contents", "item_audit", "item_versions", "items"));
        }
    }

    /**
     * Borra las tablas en el orden recibido (seguro para las FK). En H2 alcanza con el usuario de la prueba; la
     * subclase de PostgreSQL lo hace con el dueno del esquema porque teoricos_app no tiene DELETE (HU20).
     *
     * @param tables tablas de teoricos, de las dependientes a las referenciadas
     * @throws Exception si falla el borrado
     */
    protected void wipeCommittedRows(final List<String> tables) throws Exception {
        jdbc.execute("UPDATE teoricos.items SET source_item_version_id = NULL, source_item_id = NULL");
        for (final String table : tables) {
            jdbc.execute("DELETE FROM teoricos." + table);
        }
    }

    @Test
    @DisplayName("CI-75 / HU56: lista plana, UUID aleatorio estable, snake_case y ningun campo de identidad o tiempo")
    void ownerReadsAnonymousSettledAnswers() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final JsonNode result = list(seed.content().getId(), TEACHER);
        assertThat(result.size()).isEqualTo(1);
        final JsonNode row = result.get(0);
        assertThat(row.propertyNames()).containsExactlyInAnyOrder("correction_id", "content_id", "question_id", "question_number", "question_type",
                "statement", "instructions", "rubric", "points", "grade_scale", "answer", "current_score", "graded_by", "suggestion");
        assertThat(UUID.fromString(row.path("correction_id").asString()).version()).isEqualTo(4);
        assertThat(row.path("correction_id").asString()).isEqualTo(seed.correction().getId().toString());
        assertThat(row.path("content_id").asString()).isEqualTo(seed.content().getId().toString());
        assertThat(row.path("question_id").asLong()).isEqualTo(seed.detail().getContentItemId());
        assertThat(row.path("question_number").asInt()).isEqualTo(1);
        assertThat(row.path("question_type").asString()).isEqualTo("OPEN_ANSWER");
        assertThat(row.path("answer").asString()).isEqualTo("Texto respondido");
        assertThat(row.path("instructions").asString()).isEqualTo("Explicar");
        assertThat(row.path("rubric").asString()).isEqualTo("Fundamentar");
        assertThat(row.path("current_score").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(row.path("graded_by").asString()).isEqualTo("TEACHER");
        assertThat(row.path("suggestion").isNull()).isTrue();
        assertThat(list(seed.content().getId(), TEACHER)).isEqualTo(result);
    }

    @Test
    @DisplayName("HU96: una nota asentada por SYSTEM se identifica como AI sin exponer al actor")
    void systemScoreIsAi() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, ManualCorrectionService.SYSTEM_ACTOR);
        assertThat(list(seed.content().getId(), TEACHER).get(0).path("graded_by").asString()).isEqualTo("AI");
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25 / CI-75: corta AUTO pasa a TEACHER al rectificar sin cambiar su tipo")
    void userDecision20261025ShortAnswerKeepsItsTypeAndChangesScoreAuthority() throws Exception {
        final Seed seed = seed(ItemType.SHORT_ANSWER, TEACHER);
        final JsonNode automatic = list(seed.content().getId(), TEACHER).get(0);
        assertThat(automatic.path("question_type").asString()).isEqualTo("SHORT_ANSWER");
        assertThat(automatic.path("graded_by").asString()).isEqualTo("AUTO");
        assertThat(automatic.path("suggestion").isNull()).isTrue();
        assertThat(automatic.propertyNames()).containsExactlyInAnyOrder("correction_id", "content_id", "question_id", "question_number", "question_type",
                "statement", "instructions", "rubric", "points", "grade_scale", "answer", "current_score", "graded_by", "suggestion");
        mvc.perform(asTeacher(post("/api/theoretical-challenge/corrections/{id}", seed.correction().getId()), TEACHER)
                        .contentType("application/json").content("{\"points\":75,\"reason\":\"Revisar respuesta corta\"}"))
                .andExpect(status().isOk());
        final JsonNode rectified = list(seed.content().getId(), TEACHER).get(0);
        assertThat(rectified.path("correction_id").asString()).isEqualTo(automatic.path("correction_id").asString());
        assertThat(rectified.path("question_type").asString()).isEqualTo("SHORT_ANSWER");
        assertThat(rectified.path("graded_by").asString()).isEqualTo("TEACHER");
        assertThat(rectified.path("current_score").decimalValue()).isEqualByComparingTo("75.00");
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                seed.evaluation().getId().toString())).singleElement()
                .satisfies(event -> assertThat(event.getEventType()).isEqualTo("CHALLENGE_GRADE_RECTIFIED"));
        final var pending = mvc.perform(asTeacher(get("/api/theoretical-challenge/corrections/pending"), TEACHER))
                .andExpect(status().isOk()).andReturn();
        assertThat(mapper.readTree(pending.getResponse().getContentAsString()).isEmpty()).isTrue();
        mvc.perform(asTeacher(get("/api/theoretical-challenge/corrections/{id}/history", seed.correction().getId()), TEACHER))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25: otro profesor no lista ni rectifica una corta ajena")
    void userDecision20261025AnotherTeacherCannotRectifyAShortAnswer() throws Exception {
        final Seed seed = seed(ItemType.SHORT_ANSWER, TEACHER);
        mvc.perform(asTeacher(get(PATH).param("content_id", seed.content().getId().toString()), "5e771ed0-0000-4000-8000-000000000a02"))
                .andExpect(status().isNotFound());
        mvc.perform(asTeacher(post("/api/theoretical-challenge/corrections/{id}", seed.correction().getId()), "5e771ed0-0000-4000-8000-000000000a02")
                        .contentType("application/json").content("{\"points\":75,\"reason\":\"Revisar respuesta corta\"}"))
                .andExpect(status().isNotFound());
        assertThat(seed.detail().getPointsObtained()).isEqualByComparingTo("60.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRED", "PENDING"})
    @DisplayName("Decision del usuario 2026-10-25: rechazar una corta por vencimiento no fija su puntaje (el motivo corto ya no rechaza, D-J)")
    void userDecision20261025RejectedRectificationDoesNotSetTheMark(final String denial) throws Exception {
        final Seed seed = seed(ItemType.SHORT_ANSWER, TEACHER);
        seed.evaluation().setStatus(denial);
        seed.evaluation().setCorrectionDueAt(Instant.EPOCH);
        mvc.perform(asTeacher(post("/api/theoretical-challenge/corrections/{id}", seed.correction().getId()), TEACHER)
                        .contentType("application/json").content("{\"points\":75,\"reason\":\"Revision docente\"}"))
                .andExpect(status().isConflict());
        assertThat(seed.detail().getPointsObtained()).isEqualByComparingTo("60.00");
        assertThat(seed.detail().isTeacherScoreFixed()).isFalse();
    }

    @Test
    @DisplayName("A7 / HU56: el contenido ajeno y el inexistente dan 404")
    void anotherTeacherCannotReadTheContent() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        mvc.perform(asTeacher(get(PATH).param("content_id", seed.content().getId().toString()), "5e771ed0-0000-4000-8000-000000000a02"))
                .andExpect(status().isNotFound());
        mvc.perform(asTeacher(get(PATH).param("content_id", UUID.randomUUID().toString()), "5e771ed0-0000-4000-8000-000000000a02"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN"})
    @DisplayName("A7 / HU56: el alumno recibe 403 y ADMIN puede consultar un contenido existente")
    void otherRolesCannotRead(final String role) throws Exception {
        mvc.perform(get(PATH).param("content_id", UUID.randomUUID().toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, role))
                .andExpect(status().is("ADMIN".equals(role) ? 404 : 403));
    }

    @Test
    @DisplayName("HU56: un MS recibe 403 aunque afirme tener rol PROFESSOR")
    void serviceCannotRead() throws Exception {
        mvc.perform(get(PATH).param("content_id", UUID.randomUUID().toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "settled-service")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU56: sin identidad se rechaza con 401")
    void anonymousCannotRead() throws Exception {
        mvc.perform(get(PATH).param("content_id", UUID.randomUUID().toString())).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"correction", "detail", "evaluation", "contentItem", "content", "version", "item"})
    @DisplayName("HU20: ninguna de las siete tablas cruzadas puede estar dada de baja")
    void deletedRowsAreExcluded(final String deleted) throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final var question = seed.content().getItems().getFirst();
        final var target = switch (deleted) {
            case "correction" -> seed.correction();
            case "detail" -> seed.detail();
            case "evaluation" -> seed.evaluation();
            case "contentItem" -> question;
            case "content" -> seed.content();
            case "version" -> question.getItemVersion();
            case "item" -> question.getItemVersion().getItem();
            default -> throw new IllegalArgumentException("Tabla no contemplada");
        };
        target.markDeleted(Instant.now());
        entityManager.flush();
        assertThat(list(seed.content().getId(), TEACHER).isEmpty()).isTrue();
    }

    @Test
    @DisplayName("HU34/HU54: rectificar una abierta conserva UUID, audita y emite CHALLENGE_GRADE_RECTIFIED")
    void openAnswerCanBeRectified() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, ManualCorrectionService.SYSTEM_ACTOR);
        mvc.perform(asTeacher(post("/api/theoretical-challenge/corrections/{id}", seed.correction().getId()), TEACHER)
                        .contentType("application/json").content("{\"points\":75,\"reason\":\"Revision de rubrica\"}"))
                .andExpect(status().isOk());
        assertThat(list(seed.content().getId(), TEACHER).get(0).path("current_score").decimalValue())
                .isEqualByComparingTo("75.00");
        assertThat(list(seed.content().getId(), TEACHER).get(0).path("graded_by").asString()).isEqualTo("TEACHER");
        final var events = outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                seed.evaluation().getId().toString());
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getEventType()).isEqualTo("CHALLENGE_GRADE_RECTIFIED");
        mvc.perform(asTeacher(get("/api/theoretical-challenge/corrections/{id}/history", seed.correction().getId()), TEACHER))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1234"})
    @DisplayName("D-J: rectificar con un motivo vacio o corto se acepta y asienta la nota (el motivo es opcional)")
    void shortOrEmptyReasonIsAccepted(final String reason) throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        mvc.perform(asTeacher(post("/api/theoretical-challenge/corrections/{id}", seed.correction().getId()), TEACHER)
                        .contentType("application/json").content("{\"points\":75,\"reason\":\"" + reason + "\"}"))
                .andExpect(status().isOk());
        assertThat(seed.detail().getPointsObtained()).isEqualByComparingTo("75.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRED", "PENDING"})
    @DisplayName("HU82: una evaluacion EXPIRED o PENDING vencida rechaza cambios con 409")
    void expiredEvaluationCannotBeRectified(final String state) throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        seed.evaluation().setStatus(state);
        seed.evaluation().setCorrectionDueAt(Instant.EPOCH);
        mvc.perform(asTeacher(post("/api/theoretical-challenge/corrections/{id}", seed.correction().getId()), TEACHER)
                        .contentType("application/json").content("{\"points\":75,\"reason\":\"Revision de rubrica\"}"))
                .andExpect(status().isConflict());
        assertThat(seed.detail().getPointsObtained()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("HU91: la sugerencia mantiene su forma y no filtra timestamps ni el JSON libre")
    void suggestionHasTheExistingSafeShape() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        seed.correction().requestSuggestion(Instant.now());
        seed.correction().recordSuggestion(true, "FULL_COVERAGE", false,
                "{\"score\":0.8,\"ai_outcome\":\"APPLIED\",\"student_id\":\"no-debe-salir\",\"closed_at\":\"oculto\"}", Instant.now());
        final JsonNode row = list(seed.content().getId(), TEACHER).get(0);
        assertThat(row.path("suggestion").path("suggested_points").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(row.toString()).doesNotContain("student_id", "closed_at", "no-debe-salir", "suggested_at");
    }

    @Test
    @DisplayName("D24 T-R3 / review PR #165 M1: las respuestas asentadas muestran el desglose por criterio al docente")
    void settledAnswersShowTheBreakdownByCriterion() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        seed.correction().requestSuggestion(Instant.now());
        seed.correction().recordSuggestion(true, "RUBRIC_MET", false,
                "{\"score\":0.8,\"ai_outcome\":\"APPLIED\",\"criteria_scores\":[{\"key\":\"concepto\","
                        + "\"name\":\"Concepto\",\"weight\":66.7,\"score\":0.8,\"justification\":\"Explica bien\"}]}",
                Instant.now());
        final JsonNode breakdown = list(seed.content().getId(), TEACHER).get(0).path("suggestion").path("criteria_scores");
        assertThat(breakdown.size()).isOne();
        assertThat(breakdown.get(0).path("key").stringValue()).isEqualTo("concepto");
        assertThat(breakdown.get(0).path("weight").decimalValue()).isEqualByComparingTo("66.7");
        assertThat(breakdown.get(0).path("justification").stringValue()).isEqualTo("Explica bien");
    }

    @Test
    @DisplayName("Listado: una respuesta pendiente no aparece entre las notas asentadas")
    void ungradedAnswersAreExcluded() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        seed.detail().applyRecalculatedScore(POINTS, null);
        assertThat(list(seed.content().getId(), TEACHER).isEmpty()).isTrue();
    }

    @Test
    @DisplayName("A7 / HU56: la lectura admite profesor, gestor o ADMIN autenticado")
    void authorizationIsDeclaredOnTheEndpoint() throws Exception {
        final var annotation = CorrectionController.class.getMethod("settled", GatewayPrincipal.class, UUID.class, UUID.class)
                .getAnnotation(ar.edu.utn.frc.tup.p4.authz.RequirePermission.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.legacyRoles()).containsExactlyInAnyOrder("PROFESSOR", "GESTOR", "ADMIN");
    }

    @Test
    @DisplayName("Listado: content_id es obligatorio y valida UUID")
    void contentFilterIsRequiredAndValidated() throws Exception {
        mvc.perform(asTeacher(get(PATH), TEACHER)).andExpect(status().isBadRequest());
        mvc.perform(asTeacher(get(PATH).param("content_id", "invalido"), TEACHER)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Listado: filtra por contenido propio, sin mezclar otros contenidos del mismo profesor")
    void contentFilterDoesNotMixTheTeachersContents() throws Exception {
        final Seed first = seed(ItemType.OPEN_ANSWER, TEACHER);
        final Seed second = seed(ItemType.OPEN_ANSWER, TEACHER);
        assertThat(list(first.content().getId(), TEACHER).get(0).path("correction_id").asString())
                .isEqualTo(first.correction().getId().toString());
        assertThat(list(second.content().getId(), TEACHER).size()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPEN_ANSWER", "SHORT_ANSWER"})
    @DisplayName("HU56: el orden es UUID y no antiguedad, incluso para dos respuestas del mismo contenido")
    void stableOrderUsesRandomCorrectionId(final String type) throws Exception {
        final Seed seed = seed(ItemType.valueOf(type), TEACHER);
        final UUID otherId = UUID.fromString("00000000-0000-4000-8000-000000000002");
        final Instant later = seed.evaluation().getClosedAt().plusSeconds(60);
        final EvaluationEntity other = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(seed.content().getId()).contentVersion(1)
                .status(EvaluationStatus.FINAL).correction("DEFERRED").grade(new BigDecimal("60.00"))
                .createdAt(later).closedAt(later).answersSnapshot(seed.evaluation().getAnswersSnapshot()).build());
        final var detail = details.saveAndFlush(new EvaluationItemEntity(other.getId(), seed.detail().getContentItemId(),
                POINTS, new BigDecimal("60.00")));
        final var correction = new ManualCorrectionEntity(otherId, detail.getId(), later);
        correction.markCorrected(TEACHER, later);
        corrections.saveAndFlush(correction);
        final JsonNode result = list(seed.content().getId(), TEACHER);
        assertThat(result.size()).isEqualTo(2);
        assertThat(result.get(0).path("correction_id").asString()).isEqualTo(otherId.toString());
        assertThat(result.get(1).path("correction_id").asString()).isEqualTo(seed.correction().getId().toString());
        assertThat(detail.getId()).isNotEqualTo(seed.detail().getId());
        assertThat(other.getDeliveryId()).isNotEqualTo(seed.evaluation().getDeliveryId());
        for (final JsonNode row : result) {
            assertThat(row.path("question_id").asLong()).isEqualTo(seed.detail().getContentItemId());
            assertThat(row.path("question_number").asInt()).isEqualTo(1);
            assertThat(row.toString()).doesNotContain("student_id", "attempt_id", "delivery_id", "evaluation_id",
                    "evaluation_item_id", "created_at", "closed_at", "corrected_at", "due_at", "suggested_at");
        }
    }

    @Test
    @DisplayName("Decision del usuario 2026-10-25: la pregunta y su numero vienen del contenido, no del orden de correccion")
    void questionNumberUsesTheContentOrder() throws Exception {
        final Seed first = seed(ItemType.OPEN_ANSWER, TEACHER);
        final Seed second = seed(ItemType.SHORT_ANSWER, TEACHER);
        first.content().addItem(second.content().getItems().getFirst().getItemVersion(), 2, POINTS);
        final var question = contents.saveAndFlush(first.content()).getItems().getLast();
        final var detail = details.saveAndFlush(new EvaluationItemEntity(first.evaluation().getId(), question.getId(),
                POINTS, new BigDecimal("60.00")));
        final var correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), Instant.now());
        correction.markCorrected(TEACHER, Instant.now());
        corrections.saveAndFlush(correction);
        final JsonNode result = list(first.content().getId(), TEACHER);
        assertThat(result.size()).isEqualTo(2);
        assertThat(question.getId()).isNotEqualTo(first.detail().getContentItemId());
        for (final JsonNode row : result) {
            final boolean secondQuestion = row.path("correction_id").asString().equals(correction.getId().toString());
            assertThat(row.path("question_id").asLong()).isEqualTo(secondQuestion ? question.getId() : first.detail().getContentItemId());
            assertThat(row.path("question_number").asInt()).isEqualTo(secondQuestion ? 2 : 1);
        }
    }

    @Test
    @DisplayName("Bulk: el endpoint declara @RequirePermission con rol legado PROFESSOR")
    void bulkEndpointAuthorizationDeclared() throws Exception {
        final var annotation = CorrectionController.class.getMethod("bulk", GatewayPrincipal.class,
                ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest.class)
                .getAnnotation(ar.edu.utn.frc.tup.p4.authz.RequirePermission.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.legacyRoles()).contains("PROFESSOR");
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN"})
    @DisplayName("Bulk: un usuario sin rol PROFESSOR recibe 403")
    void bulkOtherRolesForbidden(final String role) throws Exception {
        mvc.perform(post(BULK_PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, role)
                        .contentType("application/json")
                        .content("{\"content_id\":\"" + UUID.randomUUID() + "\",\"question_id\":1,\"correction_ids\":[\"" + UUID.randomUUID()
                                + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo docente\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Bulk: un MS recibe 403 aunque declare rol PROFESSOR")
    void bulkServiceForbidden() throws Exception {
        mvc.perform(post(BULK_PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "settled-service")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType("application/json")
                        .content("{\"content_id\":\"" + UUID.randomUUID() + "\",\"question_id\":1,\"correction_ids\":[\"" + UUID.randomUUID()
                                + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo docente\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Bulk: sin identidad se rechaza con 401")
    void bulkAnonymousUnauthorized() throws Exception {
        mvc.perform(post(BULK_PATH)
                        .contentType("application/json")
                        .content("{\"content_id\":\"" + UUID.randomUUID() + "\",\"question_id\":1,\"correction_ids\":[\"" + UUID.randomUUID()
                                + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo docente\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("A7 / Bulk: otro profesor no puede rectificar el contenido ajeno")
    void bulkAnotherTeacherGetsNotFound() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Intento de otro docente"
                }
                """.formatted(seed.content().getId(), seed.detail().getContentItemId(), seed.correction().getId());
        mvc.perform(asTeacher(post(BULK_PATH), "5e771ed0-0000-4000-8000-000000000a02")
                        .contentType("application/json").content(body))
                .andExpect(status().isNotFound());
        assertThat(details.findById(seed.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("60.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "missing_content_id",
            "invalid_content_id",
            "missing_question_id",
            "invalid_question_id",
            "missing_correction_ids",
            "empty_correction_ids",
            "too_many_ids",
            "missing_mode",
            "full_score_with_points",
            "zero_with_points",
            "points_without_points",
            "negative_points",
            "points_excess_scale"
    })
    @DisplayName("Bulk: validaciones de entrada devuelven 400 Bad Request")
    void bulkValidationBadRequests(final String scenario) throws Exception {
        final UUID cid = UUID.randomUUID();
        final UUID corrId = UUID.randomUUID();
        final String body = switch (scenario) {
            case "missing_content_id" -> "{\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            case "invalid_content_id" -> "{\"content_id\":\"invalido\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            case "missing_question_id" -> "{\"content_id\":\"" + cid + "\",\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            case "invalid_question_id" -> "{\"content_id\":\"" + cid + "\",\"question_id\":\"invalido\",\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            case "missing_correction_ids" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            case "empty_correction_ids" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            case "too_many_ids" -> {
                final List<String> hundredOne = IntStream.range(0, 101).mapToObj(i -> "\"" + UUID.randomUUID() + "\"").toList();
                yield "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[" + String.join(",", hundredOne) + "],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo valido\"}";
            }
            case "missing_mode" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"reason\":\"Motivo valido\"}";
            case "full_score_with_points" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"FULL_SCORE\",\"points\":50,\"reason\":\"Motivo valido\"}";
            case "zero_with_points" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"ZERO\",\"points\":50,\"reason\":\"Motivo valido\"}";
            case "points_without_points" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"POINTS\",\"reason\":\"Motivo valido\"}";
            case "negative_points" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"POINTS\",\"points\":-10,\"reason\":\"Motivo valido\"}";
            case "points_excess_scale" -> "{\"content_id\":\"" + cid + "\",\"question_id\":1,\"correction_ids\":[\"" + corrId + "\"],\"mode\":\"POINTS\",\"points\":10.555,\"reason\":\"Motivo valido\"}";
            default -> throw new IllegalArgumentException("Escenario desconocido: " + scenario);
        };
        mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Bulk: falta question_id devuelve 400 con codigo de error de dominio")
    void bulkMissingQuestionIdReturnsDomainErrorCode() throws Exception {
        final UUID cid = UUID.randomUUID();
        final UUID corrId = UUID.randomUUID();
        final String body = "{\"content_id\":\"" + cid + "\",\"correction_ids\":[\"" + corrId
                + "\"],\"mode\":\"FULL_SCORE\",\"reason\":\"Motivo docente valido\"}";
        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("message").asString()).contains("correction.bulk.question_required");
    }

    @Test
    @DisplayName("HU90-CA3 (H-05) - Bulk: un null dentro de correction_ids da 400 con su campo, no 500")
    void hu90Ca3BulkNullCorrectionIdIsRejected() throws Exception {
        final String body = "{\"content_id\":\"" + UUID.randomUUID() + "\",\"question_id\":1,\"correction_ids\":[null,\""
                + UUID.randomUUID() + "\"],\"mode\":\"ZERO\",\"reason\":\"Motivo valido\"}";
        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(mapper.readTree(response.getResponse().getContentAsString()).path("message").asString())
                .contains("correction_ids: correction.bulk.required");
    }

    // 1e2147483647 lleva la escala a -Integer.MAX_VALUE: es el caso en que precision() - scale() desborda un int.
    @ParameterizedTest
    @ValueSource(strings = {"1e999999999", "1e2147483647"})
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("HU90-CA3 (H-07) - Bulk: un points con exponente enorme da 400 en points y no cambia la nota, no 500")
    void hu90Ca3BulkPointsWithAHugeExponentAreRejected(final String points) throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s"],
                    "mode": "POINTS",
                    "points": %s,
                    "reason": "Puntaje con exponente"
                }
                """.formatted(seed.content().getId(), seed.detail().getContentItemId(), seed.correction().getId(), points);
        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(mapper.readTree(response.getResponse().getContentAsString()).path("message").asString())
                .contains("points: correction.points.invalid");
        assertThat(details.findById(seed.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("60.00");
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: points superior al maximo de la pregunta da INVALID_POINTS para ese item")
    void bulkPointsExceedingQuestionMaxGivesInvalidPoints() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s"],
                    "mode": "POINTS",
                    "points": 150.00,
                    "reason": "Puntaje excesivo"
                }
                """.formatted(seed.content().getId(), seed.detail().getContentItemId(), seed.correction().getId());
        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("total").asInt()).isEqualTo(1);
        assertThat(result.path("updated").asInt()).isEqualTo(0);
        assertThat(result.path("failed").asInt()).isEqualTo(1);
        final JsonNode item = result.path("results").get(0);
        assertThat(item.path("status").asString()).isEqualTo("FAILED");
        assertThat(item.path("error").asString()).isEqualTo("INVALID_POINTS");
        assertThat(item.path("points_obtained").isNull()).isTrue();
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: lote mixto con una evaluacion EXPIRED actualiza la valida y falla la vencida")
    void bulkMixedBatchWithExpiredEvaluation() throws Exception {
        final Seed first = seed(ItemType.OPEN_ANSWER, TEACHER);
        final Long contentItemId = first.content().getItems().getFirst().getId();
        final Long versionId = first.content().getItems().getFirst().getItemVersion().getId();
        final Seed second = seedUnderContent(first.content(), contentItemId, versionId, TEACHER);

        second.evaluation().setStatus("EXPIRED");
        second.evaluation().setCorrectionDueAt(Instant.EPOCH);
        evaluations.saveAndFlush(second.evaluation());

        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s", "%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Rectificacion masiva de lote mixto"
                }
                """.formatted(first.content().getId(), contentItemId, first.correction().getId(), second.correction().getId());
        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("total").asInt()).isEqualTo(2);
        assertThat(result.path("updated").asInt()).isEqualTo(1);
        assertThat(result.path("failed").asInt()).isEqualTo(1);

        final JsonNode itemsNode = result.path("results");
        for (final JsonNode r : itemsNode) {
            if (r.path("correction_id").asString().equals(first.correction().getId().toString())) {
                assertThat(r.path("status").asString()).isEqualTo("UPDATED");
                assertThat(r.path("points_obtained").decimalValue()).isEqualByComparingTo("100.00");
                assertThat(r.path("error").isNull()).isTrue();
            } else {
                assertThat(r.path("status").asString()).isEqualTo("FAILED");
                assertThat(r.path("error").asString()).isEqualTo("EXPIRED");
                assertThat(r.path("points_obtained").isNull()).isTrue();
            }
        }

        // Verificado en base de datos:
        assertThat(details.findById(first.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("100.00");
        assertThat(details.findById(second.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("60.00");
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: idempotencia - repetir la rectificacion devuelve UNCHANGED sin nuevos eventos ni historial")
    void bulkIdempotency() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Rectificar primera vez"
                }
                """.formatted(seed.content().getId(), seed.detail().getContentItemId(), seed.correction().getId());

        // Primera llamada:
        final var res1 = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode r1 = mapper.readTree(res1.getResponse().getContentAsString());
        assertThat(r1.path("updated").asInt()).isEqualTo(1);
        assertThat(history.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(seed.correction().getId())).hasSize(1);
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                seed.evaluation().getId().toString())).hasSize(1);

        // Segunda llamada identica:
        final var res2 = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode r2 = mapper.readTree(res2.getResponse().getContentAsString());
        assertThat(r2.path("total").asInt()).isEqualTo(1);
        assertThat(r2.path("updated").asInt()).isEqualTo(0);
        assertThat(r2.path("unchanged").asInt()).isEqualTo(1);
        assertThat(r2.path("failed").asInt()).isEqualTo(0);
        assertThat(r2.path("results").get(0).path("status").asString()).isEqualTo("UNCHANGED");
        assertThat(r2.path("results").get(0).path("points_obtained").decimalValue()).isEqualByComparingTo("100.00");

        // Sin nuevo historial ni nuevo evento:
        assertThat(history.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(seed.correction().getId())).hasSize(1);
        assertThat(outbox.findByAggregateTypeAndAggregateId(CorrectionEventWriter.AGGREGATE_TYPE,
                seed.evaluation().getId().toString())).hasSize(1);
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: lote con ids de dos preguntas distintas da NOT_FOUND para la otra pregunta y no la modifica en BD")
    void bulkBatchWithIdsFromDifferentQuestionsFailsOtherQuestionAsNotFound() throws Exception {
        final Seed openSeed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final ItemEntity shortItem = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
        shortItem.addVersion("Enunciado corta", ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"clave\"]}", Instant.now());
        final var shortVersion = items.saveAndFlush(shortItem).getLatestVersion();
        openSeed.content().addItem(shortVersion, 2, POINTS);
        final var savedContent = contents.saveAndFlush(openSeed.content());
        final var shortQuestion = savedContent.getItems().getLast();
        final var shortDetail = details.saveAndFlush(new EvaluationItemEntity(openSeed.evaluation().getId(),
                shortQuestion.getId(), POINTS, new BigDecimal("60.00")));
        final var shortCorrection = new ManualCorrectionEntity(UUID.randomUUID(), shortDetail.getId(), Instant.now());
        shortCorrection.markCorrected(TEACHER, Instant.now());
        corrections.saveAndFlush(shortCorrection);

        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s", "%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Rectificar solo la primera pregunta"
                }
                """.formatted(openSeed.content().getId(), openSeed.detail().getContentItemId(),
                        openSeed.correction().getId(), shortCorrection.getId());

        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("total").asInt()).isEqualTo(2);
        assertThat(result.path("updated").asInt()).isEqualTo(1);
        assertThat(result.path("failed").asInt()).isEqualTo(1);

        for (final JsonNode r : result.path("results")) {
            if (r.path("correction_id").asString().equals(openSeed.correction().getId().toString())) {
                assertThat(r.path("status").asString()).isEqualTo("UPDATED");
                assertThat(r.path("points_obtained").decimalValue()).isEqualByComparingTo("100.00");
                assertThat(r.path("error").isNull()).isTrue();
            } else {
                assertThat(r.path("correction_id").asString()).isEqualTo(shortCorrection.getId().toString());
                assertThat(r.path("status").asString()).isEqualTo("FAILED");
                assertThat(r.path("error").asString()).isEqualTo("NOT_FOUND");
                assertThat(r.path("points_obtained").isNull()).isTrue();
            }
        }

        // Verificaciones en BD: openSeed se actualizo, shortDetail NO se toco
        assertThat(details.findById(openSeed.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("100.00");
        final var loadedShort = details.findById(shortDetail.getId()).orElseThrow();
        assertThat(loadedShort.getPointsObtained()).isEqualByComparingTo("60.00");
        assertThat(loadedShort.isTeacherScoreFixed()).isFalse();
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: lote de una sola pregunta con varias respuestas se rectifica completo")
    void bulkSingleQuestionBatchWithMultipleAnswersWorks() throws Exception {
        final Seed first = seed(ItemType.OPEN_ANSWER, TEACHER);
        final Long contentItemId = first.content().getItems().getFirst().getId();
        final Long versionId = first.content().getItems().getFirst().getItemVersion().getId();
        final Seed second = seedUnderContent(first.content(), contentItemId, versionId, TEACHER);

        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s", "%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Rectificar respuestas de la misma pregunta"
                }
                """.formatted(first.content().getId(), contentItemId,
                        first.correction().getId(), second.correction().getId());

        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("total").asInt()).isEqualTo(2);
        assertThat(result.path("updated").asInt()).isEqualTo(2);
        assertThat(result.path("failed").asInt()).isEqualTo(0);

        assertThat(details.findById(first.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("100.00");
        assertThat(details.findById(second.detail().getId()).orElseThrow().getPointsObtained())
                .isEqualByComparingTo("100.00");
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: lote de pregunta corta fija el puntaje docente")
    void bulkShortAnswerBatchFixesTeacherScore() throws Exception {
        final Seed shortSeed = seed(ItemType.SHORT_ANSWER, TEACHER);
        final Long contentItemId = shortSeed.content().getItems().getFirst().getId();
        final Long versionId = shortSeed.content().getItems().getFirst().getItemVersion().getId();
        final Seed secondShort = seedUnderContent(shortSeed.content(), contentItemId, versionId, TEACHER);

        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s", "%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Rectificar lote de pregunta corta"
                }
                """.formatted(shortSeed.content().getId(), contentItemId,
                        shortSeed.correction().getId(), secondShort.correction().getId());

        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("total").asInt()).isEqualTo(2);
        assertThat(result.path("updated").asInt()).isEqualTo(2);

        final var loadedFirst = details.findById(shortSeed.detail().getId()).orElseThrow();
        assertThat(loadedFirst.getPointsObtained()).isEqualByComparingTo("100.00");
        assertThat(loadedFirst.isTeacherScoreFixed()).isTrue();

        final var loadedSecond = details.findById(secondShort.detail().getId()).orElseThrow();
        assertThat(loadedSecond.getPointsObtained()).isEqualByComparingTo("100.00");
        assertThat(loadedSecond.isTeacherScoreFixed()).isTrue();
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("Bulk: rectificacion masiva a FULL_SCORE actualiza el puntaje")
    void bulkFullScoreWorks() throws Exception {
        final Seed seed = seed(ItemType.OPEN_ANSWER, TEACHER);
        final String body = """
                {
                    "content_id": "%s",
                    "question_id": %d,
                    "correction_ids": ["%s"],
                    "mode": "FULL_SCORE",
                    "reason": "Rectificar masivamente todo"
                }
                """.formatted(seed.content().getId(), seed.detail().getContentItemId(), seed.correction().getId());
        final var response = mvc.perform(asTeacher(post(BULK_PATH), TEACHER)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        final JsonNode result = mapper.readTree(response.getResponse().getContentAsString());
        assertThat(result.path("total").asInt()).isEqualTo(1);
        assertThat(result.path("updated").asInt()).isEqualTo(1);
        assertThat(result.path("results").get(0).path("status").asString()).isEqualTo("UPDATED");
        assertThat(result.path("results").get(0).path("points_obtained").decimalValue()).isEqualByComparingTo("100.00");
    }

    private Seed seedUnderContent(final ContentEntity content, final Long contentItemId, final Long versionId, final String actor) {
        final Instant now = Instant.now();
        final EvaluationEntity evaluation = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(content.getId()).contentVersion(1)
                .status(EvaluationStatus.FINAL).correction("DEFERRED").grade(new BigDecimal("60.00"))
                .createdAt(now).closedAt(now).answersSnapshot("[{\"item_version_id\":" + versionId
                        + ",\"response\":{\"answer\":\"Texto respondido\"}}]").build());
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                contentItemId, POINTS, new BigDecimal("60.00")));
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), now);
        correction.markCorrected(actor, now);
        return new Seed(content, evaluation, detail, corrections.saveAndFlush(correction));
    }

    private JsonNode list(final UUID contentId, final String teacher) throws Exception {
        final var response = mvc.perform(asTeacher(get(PATH).param("content_id", contentId.toString()), teacher))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(response.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("Rectificar: versiones con intentos del desafio en el curso, numeradas como el historial")
    void attemptedVersionsOfTheChallengeInTheCourse() {
        final UUID challenge = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final Instant start = Instant.parse("2026-10-01T10:00:00Z");
        final ContentEntity first = version(challenge, course, start);
        final ContentEntity second = version(challenge, course, start.plusSeconds(60));
        version(challenge, course, start.plusSeconds(120));
        final ContentEntity otherCourse = version(challenge, UUID.randomUUID(), start.plusSeconds(180));
        for (final ContentEntity attempted : List.of(first, second, second, otherCourse)) {
            evaluations.saveAndFlush(EvaluationEntity.builder().deliveryId(UUID.randomUUID())
                    .contentId(attempted.getId()).contentVersion(1).status(EvaluationStatus.FINAL)
                    .correction("DEFERRED").createdAt(start).closedAt(start).build());
        }

        assertThat(corrections.findAttemptedVersionsInCourse(TestOrganizations.PRIMARY, challenge, course))
                .containsExactly(new ManualCorrectionRepository.AttemptedVersion(second.getId(), 2, 2),
                        new ManualCorrectionRepository.AttemptedVersion(first.getId(), 1, 1));
    }

    private ContentEntity version(final UUID challenge, final UUID course, final Instant createdAt) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, createdAt);
        content.setChallengeId(challenge);
        content.setCourseCohortId(course);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        return contents.saveAndFlush(content);
    }

    private Seed seed(final ItemType type, final String actor) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("Enunciado", type, "{\"instructions\":\"Explicar\"}", "{\"rubric\":\"Fundamentar\"}", now);
        final var version = items.saveAndFlush(item).getLatestVersion();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, now);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        content.addItem(version, 1, POINTS);
        final ContentEntity savedContent = contents.saveAndFlush(content);
        final EvaluationEntity evaluation = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(content.getId()).contentVersion(1)
                .status(EvaluationStatus.FINAL).correction("DEFERRED").grade(new BigDecimal("60.00"))
                .createdAt(now).closedAt(now).answersSnapshot("[{\"item_version_id\":" + version.getId()
                        + ",\"response\":{\"answer\":\"Texto respondido\"}}]").build());
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                savedContent.getItems().getFirst().getId(), POINTS, new BigDecimal("60.00")));
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), now);
        correction.markCorrected(actor, now);
        return new Seed(savedContent, evaluation, detail, corrections.saveAndFlush(correction));
    }

    private static MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request, final String teacher) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private record Seed(ContentEntity content, EvaluationEntity evaluation, EvaluationItemEntity detail,
                        ManualCorrectionEntity correction) {
    }
}

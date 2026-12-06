package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU32 de punta a punta, contra el esquema real migrado por Flyway en PostgreSQL: el
 * cierre de HU16 corrige, guarda la nota y el detalle, y escribe CHALLENGE_CORRECTED en el
 * outbox, todo en la misma transaccion. Cubre los 7 escenarios BDD de la historia.
 */
@EnabledIf("postgresAvailable")
@SpringBootTest
class GradingOnClosurePostgresTest {

    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    private static final Instant NOW = Instant.parse("2026-09-23T12:00:00Z");

    @Autowired private EvaluationService closure;
    @Autowired private ManualGradingService manual;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository evaluationItems;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;
    @Autowired private WebApplicationContext context;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transactions;
    @MockitoSpyBean private CorrectionEventWriter eventWriter;

    private final List<Long> versionIds = new ArrayList<>();

    private final List<ItemVersionEntity> versions = new ArrayList<>();

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        // El esquema lo migro el helper con el usuario dueno; la app solo lo valida.
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @BeforeEach
    void seedItems() {
        versionIds.clear();
        versions.clear();
        versionIds.add(item(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\",\"c\"]}", "{\"correct_index\":1}"));
        versionIds.add(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}"));
        versionIds.add(item(ItemType.MATCHING, "{\"left\":[\"1\",\"2\",\"3\",\"4\"],\"right\":[\"a\",\"b\",\"c\",\"d\"]}",
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
                        + "{\"left\":\"3\",\"right\":\"c\"},{\"left\":\"4\",\"right\":\"d\"}]}"));
        versionIds.add(item(ItemType.ORDERING, "{\"items\":[\"x\",\"y\",\"z\"]}", "{\"order\":[\"x\",\"y\",\"z\"]}"));
    }

    @AfterEach
    void cleanup() throws SQLException {
        reset(eventWriter);
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.manual_correction");
            statement.execute("DELETE FROM teoricos.evaluation_item");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_audit");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    private Long item(final ItemType type, final String payload, final String criterion) {
        final ItemEntity entity = new ItemEntity(TestOrganizations.PRIMARY, "teacher", NOW);
        entity.addVersion("Q " + type, type, payload, criterion, NOW);
        final ItemVersionEntity version = items.saveAndFlush(entity).getVersions().getFirst();
        versions.add(version);
        return version.getId();
    }

    private UUID content(final CorrectionMode mode) {
        return content(mode, "25.00", "25.00", "25.00", "25.00");
    }

    /** Un contenido con un puntaje por pregunta, en el orden de {@link #versions}; suman 100. */
    private UUID content(final CorrectionMode mode, final String... points) {
        final ContentEntity entity = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", NOW);
        entity.setCorrection(mode);
        entity.setTotalPoints(new BigDecimal("100.00"));
        int order = 1;
        for (final ItemVersionEntity version : versions) {
            entity.addItem(version, order, new BigDecimal(points[order - 1]));
            order++;
        }
        return contents.saveAndFlush(entity).getId();
    }

    private UUID draft(final UUID contentId, final String answers) {
        final UUID deliveryId = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(deliveryId)
                .contentId(contentId)
                .studentId("student")
                .presentedVersions(versionIds.toString())
                .answers(answers)
                .closed(false)
                .createdAt(NOW)
                .updatedAt(NOW)
                .build());
        return deliveryId;
    }

    private String answers(final String mc, final String tf, final String matching, final String ordering) {
        return "[{\"item_version_id\":" + versionIds.get(0) + ",\"response\":" + mc + "},"
                + "{\"item_version_id\":" + versionIds.get(1) + ",\"response\":" + tf + "},"
                + "{\"item_version_id\":" + versionIds.get(2) + ",\"response\":" + matching + "},"
                + "{\"item_version_id\":" + versionIds.get(3) + ",\"response\":" + ordering + "}]";
    }

    private String allRight() {
        return answers("{\"selected_index\":1}", "{\"value\":false}",
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
                        + "{\"left\":\"3\",\"right\":\"c\"},{\"left\":\"4\",\"right\":\"d\"}]}",
                "{\"order\":[\"x\",\"y\",\"z\"]}");
    }

    private void close(final UUID deliveryId, final UUID contentId) {
        closure.dispatch(new ClosureDispatchRequest(deliveryId, null, new ContentBindingDto(contentId, 1)));
    }

    @Test
    @DisplayName("BDD 1 / BDD 5 - four types right: grade 100, four details and one CHALLENGE_CORRECTED row")
    void fourTypesRightAreGradedAndTheEventIsWritten() {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID deliveryId = draft(contentId, allRight());

        close(deliveryId, contentId);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("100.00");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId()))
                .hasSize(4)
                .allSatisfy(item -> assertThat(item.getPointsObtained()).isEqualByComparingTo(item.getPointsAssigned()));

        final List<OutboxEventEntity> events = outbox.findByAggregateTypeAndAggregateId(
                CorrectionEventWriter.AGGREGATE_TYPE, evaluation.getId().toString());
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo("CHALLENGE_CORRECTED");
            assertThat(event.getStatus()).isEqualTo("PENDING");
            assertThat(event.getKafkaKey()).isEqualTo(deliveryId.toString());
            assertThat(event.getCreatedAt()).isEqualTo(evaluation.getClosedAt());
            final JsonNode envelope = mapper.readTree(event.getPayload());
            assertThat(envelope.path("event_id").asText()).isEqualTo(event.getEventId().toString());
            assertThat(envelope.path("event_type").asText()).isEqualTo("CHALLENGE_CORRECTED");
            assertThat(envelope.path("producer").asText()).isEqualTo("theoretical-challenge-service");
            assertThat(envelope.path("timestamp").asText()).endsWith("Z");
            final JsonNode payload = envelope.path("payload");
            assertThat(payload.path("attempt_id").asText()).isEqualTo(deliveryId.toString());
            assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("100.00");
            assertThat(payload.path("status").asText()).isEqualTo("COMPLETED");
            // El aprobado lo decide el motor con su umbral: nosotros solo mandamos la nota.
            assertThat(payload.has("aprobado")).isFalse();
            assertThat(event.getPayload()).doesNotContain("criterion").doesNotContain("response");
        });
        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns "
                + "WHERE table_schema = 'teoricos' AND table_name = 'outbox_event' AND column_name = 'created_at'",
                String.class)).isEqualTo("timestamp with time zone");
    }

    @Test
    @DisplayName("BDD 2 / BDD 3 - matching half right and ordering swapped: 25 + 25 + 12.50 + 0 = 62.50")
    void partialMatchingAndSwappedOrdering() {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID deliveryId = draft(contentId, answers("{\"selected_index\":1}", "{\"value\":false}",
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"},"
                        + "{\"left\":\"3\",\"right\":\"d\"},{\"left\":\"4\",\"right\":\"c\"}]}",
                "{\"order\":[\"y\",\"x\",\"z\"]}"));

        close(deliveryId, contentId);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("62.50");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId()))
                .extracting(EvaluationItemEntity::getPointsObtained)
                .map(BigDecimal::stripTrailingZeros)
                .containsExactlyInAnyOrder(new BigDecimal("25"), new BigDecimal("25"), new BigDecimal("12.5"), BigDecimal.ZERO);
    }

    /** A fifth question: true/false with "false" as key, that takes away what it is worth if answered wrong. */
    private void penalizedTrueFalse() {
        versionIds.add(item(ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false,\"scoring\":{\"floor\":-100}}"));
    }

    /** The four seeded answers plus one for the fifth question. */
    private String withFifthAnswer(final String fourAnswers, final String fifth) {
        return fourAnswers.substring(0, fourAnswers.length() - 1)
                + ",{\"item_version_id\":" + versionIds.get(4) + ",\"response\":" + fifth + "}]";
    }

    @Test
    @DisplayName("Penalty - a wrong answer on a penalized question stores minus its points: 80 - 20 = 60")
    void penalizedWrongAnswerIsStoredAndSubtracts() {
        penalizedTrueFalse();
        final UUID contentId = content(CorrectionMode.IMMEDIATE, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID deliveryId = draft(contentId, withFifthAnswer(allRight(), "{\"value\":true}"));

        close(deliveryId, contentId);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("60.00");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId()))
                .extracting(EvaluationItemEntity::getPointsObtained)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactlyInAnyOrder(new BigDecimal("20"), new BigDecimal("20"), new BigDecimal("20"),
                        new BigDecimal("20"), new BigDecimal("-20"));
    }

    @Test
    @DisplayName("Penalty - everything wrong leaves the grade at 0, never below, and the detail keeps the -20")
    void penaltiesNeverTakeTheGradeBelowZero() {
        penalizedTrueFalse();
        final UUID contentId = content(CorrectionMode.IMMEDIATE, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID deliveryId = draft(contentId, withFifthAnswer(answers("{\"selected_index\":0}", "{\"value\":true}",
                "{\"pairs\":[]}", "{\"order\":[\"z\",\"x\",\"y\"]}"), "{\"value\":true}"));

        close(deliveryId, contentId);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("0.00");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId()))
                .extracting(EvaluationItemEntity::getPointsObtained)
                .usingElementComparator(BigDecimal::compareTo)
                .contains(new BigDecimal("-20"));
    }

    @Test
    @DisplayName("HU33 - DEFERRED conserva puntajes objetivos y una pregunta pendiente sin emitir evento")
    void deferredContentIsPartiallyGraded() {
        versionIds.add(item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}"));
        final UUID contentId = content(CorrectionMode.DEFERRED, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID deliveryId = draft(contentId, allRight());

        close(deliveryId, contentId);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isNull();
        assertThat(evaluation.getStatus()).isEqualTo("PENDING");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId())).hasSize(5)
                .filteredOn(detail -> detail.getPointsObtained() == null)
                .extracting(EvaluationItemEntity::getStatus).containsExactly("PENDING");
        assertThat(outbox.count()).isZero();
    }

    @Test
    void concurrentManualRetriesWriteOnlyOneCorrectionEvent() throws Exception {
        versionIds.add(item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}"));
        final UUID contentId = content(CorrectionMode.DEFERRED, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID attempt = draft(contentId, allRight());
        close(attempt, contentId);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = evaluationItems.findByEvaluationId(evaluation.getId()).stream()
                .filter(detail -> detail.getPointsObtained() == null).findFirst().orElseThrow();
        final var ready = new java.util.concurrent.CountDownLatch(2);
        final var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            final java.util.concurrent.Callable<Void> correction = () -> {
                ready.countDown();
                start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                manual.recordScore(evaluation.getId(), pending.getContentItemId(), BigDecimal.TEN);
                return null;
            };
            final var first = executor.submit(correction);
            final var second = executor.submit(correction);
            assertThat(ready.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            start.countDown();
            first.get(20, java.util.concurrent.TimeUnit.SECONDS);
            second.get(20, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString())).hasSize(1);
        assertThat(evaluations.findById(evaluation.getId()).orElseThrow().getGrade()).isEqualByComparingTo("90.00");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"[]", " [ \n\t ] "})
    void emptyDeferredClosurePublishesZeroOnceForSubmissionAndExpiration(final String answers) {
        versionIds.add(item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}"));
        final UUID contentId = content(CorrectionMode.DEFERRED, "20.00", "20.00", "20.00", "20.00", "20.00");
        for (final boolean expire : List.of(false, true)) {
            final UUID attempt = draft(contentId, answers);
            if (expire) {
                assertThat(closure.expire(attempt)).isTrue();
            } else {
                closure.submit("student", attempt);
            }
            closure.submit("student", attempt);
            assertThat(closure.expire(attempt)).isFalse();
            final EvaluationEntity evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
            assertThat(evaluation.getGrade()).isEqualByComparingTo("0.00");
            assertThat(evaluation.getStatus()).isEqualTo("NO_ANSWERS");
            assertThat(evaluationItems.findByEvaluationId(evaluation.getId())).isEmpty();
            assertThat(drafts.findByDeliveryId(attempt).orElseThrow().isClosed()).isTrue();
            assertThat(closure.correction(attempt).quality()).isEqualByComparingTo("0.00");
            assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString()))
                    .filteredOn(event -> event.getEventType().equals("CHALLENGE_CORRECTED"))
                    .singleElement().satisfies(event -> {
                        final JsonNode payload = mapper.readTree(event.getPayload()).path("payload");
                        assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("0.00");
                        assertThat(payload.path("status").asText()).isEqualTo("COMPLETED");
                    });
        }
    }

    @Test
    void evaluationAndDetailStatesUseTheSameExtensibleReferenceTable() throws SQLException {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID attempt = draft(contentId, allRight());
        close(attempt, contentId);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final Long detailId = evaluationItems.findByEvaluationId(evaluation.getId()).getFirst().getId();
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            owner.setAutoCommit(false);
            try {
                final String evaluationWhere = " WHERE id = '" + evaluation.getId() + "'";
                final String itemWhere = " WHERE id = " + detailId;
                final var checkpoint = owner.setSavepoint();
                assertThatThrownBy(() -> statement.executeUpdate(
                        "UPDATE teoricos.evaluation SET status = 'HU33_UNKNOWN'" + evaluationWhere))
                        .isInstanceOfSatisfying(SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("23503"));
                owner.rollback(checkpoint);
                assertThatThrownBy(() -> statement.executeUpdate(
                        "UPDATE teoricos.evaluation_item SET status = 'HU33_UNKNOWN'" + itemWhere))
                        .isInstanceOfSatisfying(SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("23503"));
                owner.rollback(checkpoint);
                statement.executeUpdate("INSERT INTO teoricos.evaluation_statuses (code) VALUES ('HU33_FUTURE')");
                assertThat(statement.executeUpdate(
                        "UPDATE teoricos.evaluation SET status = 'HU33_FUTURE'" + evaluationWhere)).isEqualTo(1);
                assertThat(statement.executeUpdate(
                        "UPDATE teoricos.evaluation_item SET status = 'HU33_FUTURE'" + itemWhere)).isEqualTo(1);
            } finally {
                owner.rollback();
            }
        }
    }

    @Test
    void failingEmptyDeferredEventRollsBackClosureAndZeroGrade() {
        versionIds.add(item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}"));
        final UUID contentId = content(CorrectionMode.DEFERRED, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID attempt = draft(contentId, "[]");
        doThrow(new IllegalStateException("fallo de outbox")).when(eventWriter).write(any());
        assertThatThrownBy(() -> closure.submit("student", attempt)).isInstanceOf(IllegalStateException.class);
        assertThat(evaluations.findByDeliveryId(attempt)).isEmpty();
        assertThat(drafts.findByDeliveryId(attempt).orElseThrow().isClosed()).isFalse();
        assertThat(outbox.count()).isZero();
    }

    @Test
    void failingManualCorrectionEventRollsBackTheScoreAndFinalState() {
        versionIds.add(item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}"));
        final UUID contentId = content(CorrectionMode.DEFERRED, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID attempt = draft(contentId, allRight());
        close(attempt, contentId);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = evaluationItems.findByEvaluationId(evaluation.getId()).stream()
                .filter(detail -> detail.getPointsObtained() == null).findFirst().orElseThrow();
        doThrow(new IllegalStateException("fallo de outbox")).when(eventWriter).write(any());

        assertThatThrownBy(() -> manual.recordScore(evaluation.getId(), pending.getContentItemId(), BigDecimal.TEN))
                .isInstanceOf(IllegalStateException.class);

        assertThat(evaluations.findById(evaluation.getId()).orElseThrow().getStatus()).isEqualTo("PENDING");
        assertThat(evaluationItems.findById(pending.getId()).orElseThrow().getPointsObtained()).isNull();
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString())).isEmpty();
    }

    @Test
    void callerAuditFailureRollsBackManualScoreAndCorrectionEvent() {
        versionIds.add(item(ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}"));
        final UUID contentId = content(CorrectionMode.DEFERRED, "20.00", "20.00", "20.00", "20.00", "20.00");
        final UUID attempt = draft(contentId, allRight());
        close(attempt, contentId);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = evaluationItems.findByEvaluationId(evaluation.getId()).stream()
                .filter(detail -> detail.getPointsObtained() == null).findFirst().orElseThrow();
        assertThatThrownBy(() -> transactions.execute(status -> {
            manual.recordScore(evaluation.getId(), pending.getContentItemId(), BigDecimal.TEN);
            throw new IllegalStateException("fallo de auditoria HU34 en la transaccion de HU36");
        })).isInstanceOf(IllegalStateException.class);
        final var stored = evaluations.findById(evaluation.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo("PENDING");
        assertThat(stored.getGrade()).isNull();
        assertThat(evaluationItems.findById(pending.getId()).orElseThrow().getPointsObtained()).isNull();
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString())).isEmpty();
    }

    @Test
    @DisplayName("BDD 6 - a 'nota' or 'aprobado' sent by the caller is ignored: the grade is always ours")
    void gradeSentByTheCallerIsIgnored() throws Exception {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID deliveryId = draft(contentId, answers("{\"selected_index\":1}", "{\"value\":false}", "{}", "{}"));
        final MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        final String body = "{\"delivery_id\":\"" + deliveryId + "\",\"aprobado\":true,\"nota\":100,"
                + "\"content_binding\":{\"content_id\":\"" + contentId + "\",\"version\":1}}";

        mvc.perform(post("/api/theoretical-challenge/evaluations")
                        .param(OrganizationGuard.ORGANIZATION_PARAM, TestOrganizations.PRIMARY.toString())
                        .contentType("application/json")
                        .content(body)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "engine-challenge-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,theoretical-challenge.correction.request")
                        .header("X-Firma-Despacho", "valid-stub-signature"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.nota").doesNotExist())
                .andExpect(jsonPath("$.grade").doesNotExist());

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("BDD 7 / CA9 - two dispatches with the same deliveryId: one grading and one event")
    void retriedDispatchDoesNotGradeTwice() {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID deliveryId = draft(contentId, allRight());

        close(deliveryId, contentId);
        close(deliveryId, contentId);

        assertThat(evaluations.count()).isEqualTo(1);
        assertThat(evaluationItems.count()).isEqualTo(4);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("CA7 - if writing the event fails, neither the evaluation, its detail nor the event remain")
    void failureAfterSavingTheEvaluationRollsEverythingBack() {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID deliveryId = draft(contentId, allRight());
        doThrow(new IllegalStateException("fallo al escribir el evento")).when(eventWriter).write(any());

        assertThatThrownBy(() -> close(deliveryId, contentId)).isInstanceOf(IllegalStateException.class);

        assertThat(evaluations.findByDeliveryId(deliveryId)).isEmpty();
        assertThat(evaluationItems.count()).isZero();
        assertThat(outbox.count()).isZero();
        assertThat(drafts.findByDeliveryId(deliveryId).orElseThrow().isClosed()).isFalse();
    }

    @Test
    @DisplayName("CA8 - unanswered and malformed answers score 0 without breaking the rest")
    void unansweredAndMalformedAnswersScoreZero() {
        final UUID contentId = content(CorrectionMode.IMMEDIATE);
        final UUID deliveryId = draft(contentId, "[{\"item_version_id\":" + versionIds.get(1)
                + ",\"response\":{\"value\":false}},{\"item_version_id\":" + versionIds.get(0) + ",\"response\":\"b\"}]");

        close(deliveryId, contentId);

        final EvaluationEntity evaluation = evaluations.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("25.00");
        assertThat(evaluationItems.findByEvaluationId(evaluation.getId())).hasSize(4);
    }
}

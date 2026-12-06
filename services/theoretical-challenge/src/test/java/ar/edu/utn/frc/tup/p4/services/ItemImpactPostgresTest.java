package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortStateEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStateRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU51 contra el esquema real migrado por Flyway: la vista del impacto con 2.000 entregas afectadas responde en
 * menos de 1 s (requisito de performance de la HU), filtra en SQL las entregas dadas de baja, y la guarda de
 * curso archivado cruza la proyeccion {@code course_cohort_state} con la cohorte del contenido.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ItemImpactPostgresTest {

    /** La cantidad de entregas afectadas que pide la HU. */
    private static final int SUBMISSIONS = 2_000;

    /** El limite de la HU para la vista del impacto. */
    private static final Duration LIMIT = Duration.ofSeconds(1);

    private static final String TEACHER = "teacher-hu51-pg";

    private static final String OPTIONS = "{\"options\":[\"Java\",\"Go\",\"C\"]}";

    @Autowired private ItemService itemService;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private CourseCohortStateRepository cohortStates;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;

    private final List<UUID> cohorts = new ArrayList<>();

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        // Contexto propio y sin concurrencia: pocas conexiones, para no agotar las del contenedor compartido.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner()) {
            run(owner, "DELETE FROM teoricos.evaluation WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE author_id = ?)");
            run(owner, "DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE author_id = ?)");
            run(owner, "DELETE FROM teoricos.challenge_owner WHERE author_id = ?");
            run(owner, "DELETE FROM teoricos.recalculation WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE author_id = ?)");
            run(owner, "DELETE FROM teoricos.contents WHERE author_id = ?");
            // Las copias apuntan a versiones del banco: se borran antes que ellas.
            run(owner, "DELETE FROM teoricos.item_audit WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ? AND source_item_id IS NOT NULL)");
            run(owner, "DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ? AND source_item_id IS NOT NULL)");
            run(owner, "DELETE FROM teoricos.items WHERE author_id = ? AND source_item_id IS NOT NULL");
            run(owner, "DELETE FROM teoricos.item_audit WHERE item_id IN (SELECT id FROM teoricos.items WHERE author_id = ?)");
            run(owner, "DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ?)");
            run(owner, "DELETE FROM teoricos.items WHERE author_id = ?");
            for (final UUID cohort : cohorts) {
                try (PreparedStatement statement = owner.prepareStatement(
                        "DELETE FROM teoricos.course_cohort_state WHERE course_cohort_id = ?")) {
                    statement.setObject(1, cohort);
                    statement.executeUpdate();
                }
            }
        }
    }

    @Test
    @DisplayName("HU51 performance: la vista del impacto responde en menos de 1 s con 2.000 entregas afectadas, y no "
            + "cuenta las dadas de baja, las vacias ni las vencidas por el motor")
    void theImpactOfTwoThousandSubmissionsTakesLessThanOneSecond() {
        final Question question = questionInAContent(null);
        insertSubmissions(question, SUBMISSIONS);
        insertDecoys(question);
        final ItemRequestDto keyChange = keyChange();
        // Calentamiento: la primera llamada paga la carga de clases y el plan de las consultas.
        itemService.previewImpact(TestOrganizations.PRIMARY, question.itemId(), keyChange, TEACHER);

        final long start = System.nanoTime();
        final ItemImpactResponse impact = itemService.previewImpact(TestOrganizations.PRIMARY, question.itemId(), keyChange, TEACHER);
        final Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(impact.editClassification()).isEqualTo(EditClassification.RECALCULATION);
        assertThat(impact.estimatedSubmissions()).isEqualTo(SUBMISSIONS);
        assertThat(impact.affectedContents()).singleElement()
                .satisfies(content -> assertThat(content.submissions()).isEqualTo(SUBMISSIONS));
        assertThat(elapsed).as("la vista del impacto con %d entregas", SUBMISSIONS).isLessThan(LIMIT);
    }

    @Test
    @DisplayName("HU51 CA3 (CI-54) en PostgreSQL: la pregunta de un contenido de una cohorte archivada no se edita")
    void anArchivedCohortBlocksTheEditOnPostgres() {
        final UUID cohort = UUID.randomUUID();
        cohorts.add(cohort);
        final Question question = questionInAContent(cohort);
        cohortStates.saveAndFlush(new CourseCohortStateEntity(cohort, TestOrganizations.PRIMARY, Instant.now(), Instant.now()));

        assertThatThrownBy(() -> itemService.previewImpact(TestOrganizations.PRIMARY, question.itemId(), keyChange(), TEACHER))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_COURSE_ARCHIVED));
        final ItemRequestDto confirmed = keyChange();
        confirmed.setRecalculationConfirmed(true);
        assertThatThrownBy(() -> itemService.updateItem(TestOrganizations.PRIMARY, question.itemId(), confirmed, TEACHER))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_COURSE_ARCHIVED));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class,
                question.itemId())).as("no se crea version").isEqualTo(1);
    }

    @Test
    @DisplayName("Una copia usada por un cuestionario se simula (transaccion de solo lectura) y se edita en "
            + "PostgreSQL, y con el desafio dado de baja ambas dan 409")
    void aQuizCopyIsSimulatedAndEditedOnPostgres() {
        final Question copy = copyInAContent();

        final ItemImpactResponse impact = itemService.previewImpact(TestOrganizations.PRIMARY, copy.itemId(), keyChange(), TEACHER);
        assertThat(impact.editClassification()).isEqualTo(EditClassification.RECALCULATION);

        final ItemRequestDto confirmed = keyChange();
        confirmed.setRecalculationConfirmed(true);
        itemService.updateItem(TestOrganizations.PRIMARY, copy.itemId(), confirmed, TEACHER);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?", Integer.class,
                copy.itemId())).isEqualTo(2);

        final UUID challenge = jdbc.queryForObject("SELECT challenge_id FROM teoricos.contents WHERE id = ?",
                UUID.class, copy.contentId());
        jdbc.update("INSERT INTO teoricos.challenge_owner (challenge_id, organization_id, author_id, claimed_at, "
                + "deactivated_at, deactivated_by) VALUES (?, ?, ?, now(), now(), ?)",
                challenge, TestOrganizations.PRIMARY, TEACHER, TEACHER);
        assertThatThrownBy(() -> itemService.previewImpact(TestOrganizations.PRIMARY, copy.itemId(), keyChange(), TEACHER))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> itemService.updateItem(TestOrganizations.PRIMARY, copy.itemId(), confirmed, TEACHER))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    /** Una copia de una pregunta del banco, usada por un contenido sin curso del mismo autor. */
    private Question copyInAContent() {
        return new TransactionTemplate(transactionManager).execute(status -> {
            final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
            final ItemVersionEntity source = bank.addVersion("Que lenguaje compila a bytecode?",
                    ItemType.MULTIPLE_CHOICE, OPTIONS, "{\"correct_index\":1}", Instant.now());
            items.saveAndFlush(bank);
            final ItemEntity copy = ItemEntity.copyOf(source, TEACHER, Instant.now());
            items.save(copy);
            final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, Instant.now());
            content.setChallengeId(UUID.randomUUID());
            content.setTotalPoints(new BigDecimal("100.00"));
            content.setCorrection(CorrectionMode.IMMEDIATE);
            content.addItem(copy.getLatestVersion(), 1, new BigDecimal("100.00"));
            contents.save(content);
            return new Question(copy.getId(), copy.getLatestVersion().getId(), content.getId());
        });
    }

    /**
     * Una pregunta de opcion multiple en un contenido inmediato, en la cohorte dada.
     *
     * @param cohort la cohorte del contenido, o {@code null}
     * @return la pregunta, su version y el contenido
     */
    private Question questionInAContent(final UUID cohort) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, Instant.now());
            final ItemVersionEntity version = item.addVersion("Que lenguaje compila a bytecode?", ItemType.MULTIPLE_CHOICE,
                    OPTIONS, "{\"correct_index\":1}", Instant.now());
            items.save(item);
            final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, Instant.now());
            content.setChallengeId(UUID.randomUUID());
            content.setTotalPoints(new BigDecimal("100.00"));
            content.setCorrection(CorrectionMode.IMMEDIATE);
            content.setCourseCohortId(cohort);
            content.addItem(version, 1, new BigDecimal("100.00"));
            contents.save(content);
            return new Question(item.getId(), version.getId(), content.getId());
        });
    }

    private void insertSubmissions(final Question question, final int count) {
        final String answers = "[{\"item_version_id\": " + question.versionId() + ", \"response\": {\"selected_index\": 0}}]";
        final List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rows.add(new Object[] {UUID.randomUUID(), UUID.randomUUID(), question.contentId(), answers,
                i % 2 == 0 ? "PENDING" : "FINAL", i % 2 == 0 ? null : new BigDecimal("50.00"), null, null});
        }
        insert(rows);
    }

    /** Entregas de la misma pregunta que no se recalcularian. */
    private void insertDecoys(final Question question) {
        final String answers = "[{\"item_version_id\": " + question.versionId() + ", \"response\": {\"selected_index\": 0}}]";
        final Timestamp now = Timestamp.from(Instant.now());
        insert(List.of(
                new Object[] {UUID.randomUUID(), UUID.randomUUID(), question.contentId(), answers, "PENDING", null, null, now},
                new Object[] {UUID.randomUUID(), UUID.randomUUID(), question.contentId(), "[]", "PENDING", null, null, null},
                new Object[] {UUID.randomUUID(), UUID.randomUUID(), question.contentId(), answers, "FINAL", null, null, null},
                new Object[] {UUID.randomUUID(), UUID.randomUUID(), question.contentId(), answers, "PENDING", null, now,
                    null}));
    }

    /**
     * Inserta entregas sin pasar por el cierre: lo que se mide es la vista del impacto.
     *
     * @param rows id, delivery_id, content_id, answers_snapshot, status, grade, engine_expired_at, deleted_at
     */
    private void insert(final List<Object[]> rows) {
        jdbc.batchUpdate("INSERT INTO teoricos.evaluation (id, delivery_id, content_id, answers_snapshot, status, "
                + "correction, grade, engine_expired_at, deleted_at, created_at) "
                + "VALUES (?, ?, ?, CAST(? AS jsonb), ?, 'IMMEDIATE', ?, ?, ?, now())", rows);
    }

    private ItemRequestDto keyChange() {
        return ItemRequestDto.builder().type(ItemType.MULTIPLE_CHOICE).statement("Que lenguaje compila a bytecode?")
                .payload(mapper.readTree(OPTIONS)).criterion(mapper.readTree("{\"correct_index\":0}")).build();
    }

    private static void run(final Connection owner, final String sql) throws SQLException {
        try (PreparedStatement statement = owner.prepareStatement(sql)) {
            statement.setString(1, TEACHER);
            statement.executeUpdate();
        }
    }

    /**
     * La pregunta armada para el test.
     *
     * @param itemId    la pregunta
     * @param versionId su version
     * @param contentId el contenido que la usa
     */
    private record Question(long itemId, long versionId, UUID contentId) {
    }
}

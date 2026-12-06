package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionPointsRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentPointsEditor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HU49 contra PostgreSQL real: lo que depende de la base y no se puede probar en H2.
 *
 * <ul>
 *   <li>Los puntajes se guardan como decimal fijo, {@code NUMERIC(5,2)}, y no como coma
 *   flotante: 33,33 + 33,33 + 33,34 da 100,00 exacto (extra del CA).</li>
 *   <li>La edicion guarda los puntajes nuevos exactos.</li>
 * </ul>
 */
@EnabledIfDockerAvailable
@SpringBootTest
class ContentPointsPostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-04T12:00:00Z");
    private static final String TEACHER = "teacher-points-49";


    @Autowired private ContentPointsEditor editor;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;

    private UUID contentId;
    private List<Long> versionIds;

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
    }

    @BeforeEach
    void setUp() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        final List<String> points = List.of("33.33", "33.33", "33.34");
        for (int i = 0; i < points.size(); i++) {
            ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
            item.addVersion("Pregunta " + i, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
            item = items.saveAndFlush(item);
            content.addItem(item.getLatestVersion(), i + 1, new BigDecimal(points.get(i)));
        }
        contentId = contents.saveAndFlush(content).getId();
        versionIds = jdbc.queryForList(
                "SELECT item_version_id FROM teoricos.content_items WHERE content_id = ? ORDER BY item_order",
                Long.class, contentId);
    }

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.evaluation_revision");
            statement.execute("DELETE FROM teoricos.recalculation");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("HU49 extra del CA (CI-69): los puntajes son NUMERIC(5,2) y 33,33 + 33,33 + 33,34 suma 100,00 exacto")
    void hu49PointsAreFixedDecimalAndTheThreeWayShareAddsUpExactly() {
        final Map<String, Object> column = jdbc.queryForMap("""
                SELECT data_type, numeric_precision, numeric_scale FROM information_schema.columns
                WHERE table_schema = 'teoricos' AND table_name = 'content_items' AND column_name = 'points'
                """);
        assertEquals("numeric", column.get("data_type"), "el puntaje no es decimal fijo");
        assertEquals(5, ((Number) column.get("numeric_precision")).intValue());
        assertEquals(2, ((Number) column.get("numeric_scale")).intValue());

        // La suma la hace PostgreSQL: con double precision daria 99.99999999999999 o similar.
        final BigDecimal sum = jdbc.queryForObject(
                "SELECT sum(points) FROM teoricos.content_items WHERE content_id = ?", BigDecimal.class, contentId);
        assertEquals(new BigDecimal("100.00"), sum);
    }

    @Test
    @DisplayName("HU49: editar puntajes sobre PostgreSQL los guarda exactos")
    void hu49EditingStoresTheNewPointsExactly() {
        editor.updatePoints(TEACHER, contentId, request("50.00", "25.50", "24.50"));

        assertEquals(List.of(new BigDecimal("50.00"), new BigDecimal("25.50"), new BigDecimal("24.50")),
                storedPoints());
    }

    private List<BigDecimal> storedPoints() {
        return jdbc.queryForList(
                "SELECT points FROM teoricos.content_items WHERE content_id = ? ORDER BY item_order",
                BigDecimal.class, contentId);
    }

    @Test
    @DisplayName("D-G: 33,33 + 33,33 + 33,33 se guarda con el total nominal 100,00 sin violar ck_contents_total_points")
    void dgThreeRoundedThirdsAreStoredUnderTheNominalTotal() {
        editor.updatePoints(TEACHER, contentId, request("33.33", "33.33", "33.33"));

        final BigDecimal total = jdbc.queryForObject(
                "SELECT total_points FROM teoricos.contents WHERE id = ?", BigDecimal.class, contentId);
        assertEquals(new BigDecimal("100.00"), total);
        final BigDecimal sum = jdbc.queryForObject(
                "SELECT sum(points) FROM teoricos.content_items WHERE content_id = ?", BigDecimal.class, contentId);
        assertEquals(new BigDecimal("99.99"), sum, "cada pregunta conserva el puntaje que escribio el profesor");
    }

    private UpdateContentPointsRequest request(final String... points) {
        return new UpdateContentPointsRequest(List.of(
                new QuestionPointsRequest(versionIds.get(0), new BigDecimal(points[0])),
                new QuestionPointsRequest(versionIds.get(1), new BigDecimal(points[1])),
                new QuestionPointsRequest(versionIds.get(2), new BigDecimal(points[2]))));
    }
}

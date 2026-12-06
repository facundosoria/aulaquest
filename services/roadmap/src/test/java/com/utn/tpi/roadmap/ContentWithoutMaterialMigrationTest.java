package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V122 apaga solo los nodos CONTENT disponibles, vivos y sin material (sin content_id y con
 * resource_url nula o en blanco); es idempotente y no toca otros tipos ni nodos con material.
 */
class ContentWithoutMaterialMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void openDatabase() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:content-material-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    @Test
    void switchesOffOnlyAvailableAliveContentNodesWithoutMaterialAndIsIdempotent() {
        migrateTo("119");
        UUID section = insertSection();
        UUID nullUrl = insertNode(section, 1, "CONTENT", null, null, false);
        UUID blankUrl = insertNode(section, 2, "CONTENT", null, "  ", false);
        UUID emptyUrl = insertNode(section, 3, "CONTENT", null, "", false);
        UUID withUrl = insertNode(section, 4, "CONTENT", null, "https://example.com/a", false);
        UUID withContent = insertNode(section, 5, "CONTENT", UUID.randomUUID(), null, false);
        UUID challenge = insertNode(section, 6, "PRACTICAL_CHALLENGE", null, null, false);
        UUID deleted = insertNode(section, 7, "CONTENT", null, null, true);
        UUID alreadyOff = insertNode(section, 8, "CONTENT", null, null, false);
        jdbc.update("UPDATE node SET available = FALSE WHERE id = ?", alreadyOff);

        migrateTo("122");

        assertThat(available(nullUrl)).isFalse();
        assertThat(available(blankUrl)).isFalse();
        assertThat(available(emptyUrl)).isFalse();
        assertThat(available(withUrl)).isTrue();
        assertThat(available(withContent)).isTrue();
        assertThat(available(challenge)).isTrue();
        assertThat(available(deleted)).isTrue();
        assertThat(available(alreadyOff)).isFalse();

        // Idempotente: volver a correr el UPDATE no cambia nada más.
        int touched = jdbc.update("UPDATE node SET available = FALSE WHERE type = 'CONTENT' AND available = TRUE "
                + "AND deleted_at IS NULL AND content_id IS NULL AND (resource_url IS NULL OR TRIM(resource_url) = '')");
        assertThat(touched).isZero();
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private UUID insertSection() {
        UUID roadmap = UUID.randomUUID();
        UUID section = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, TRUE, 'Content migration')",
                roadmap, UUID.randomUUID(), TestOrganization.ID);
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', 1, CURRENT_TIMESTAMP)", section, roadmap);
        return section;
    }

    private UUID insertNode(UUID section, int order, String type, UUID contentId, String resourceUrl,
                            boolean deleted) {
        UUID node = UUID.randomUUID();
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, content_id, resource_url, "
                + "available, created_at, deleted_at) VALUES (?, ?, ?, ?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP, "
                + (deleted ? "CURRENT_TIMESTAMP" : "NULL") + ")",
                node, section, type, "n-" + order, order, contentId, resourceUrl);
        return node;
    }

    private boolean available(UUID node) {
        return jdbc.queryForObject("SELECT available FROM node WHERE id = ?", Boolean.class, node);
    }
}

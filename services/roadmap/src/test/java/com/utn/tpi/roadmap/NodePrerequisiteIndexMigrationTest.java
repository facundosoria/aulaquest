package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V99 builds on both an empty schema and existing active/soft-deleted prerequisite edges. */
class NodePrerequisiteIndexMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private static final String EDGE_INSERT = "INSERT INTO node_prerequisite "
            + "(id, node_id, prerequisite_node_id, created_at, deleted_at) "
            + "VALUES (?, ?, ?, CURRENT_TIMESTAMP, ?)";

    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void openDatabase() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:prerequisite-index-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    @Test
    void freshSchemaHasReverseLookupIndex() {
        migrateTo("99");

        assertReverseIndex();
    }

    @Test
    void rerunningFlywayDoesNotReapplyTheIndexMigration() {
        migrateTo("99");

        var result = Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target("99").load().migrate();

        assertThat(result.migrationsExecuted).isZero();
        assertReverseIndex();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history "
                + "WHERE version = '99' AND success = TRUE", Integer.class)).isEqualTo(1);
    }

    @Test
    void reverseIndexPreservesBothForeignKeys() {
        migrateTo("99");
        UUID existing = insertNode(insertSection(), 1);
        UUID missing = UUID.randomUUID();

        assertThatThrownBy(() -> jdbc.update(EDGE_INSERT, UUID.randomUUID(), existing, missing, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(EDGE_INSERT, UUID.randomUUID(), missing, existing, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void upgradePreservesEdgesAndPairUniqueness() {
        migrateTo("98");
        UUID section = insertSection();
        UUID prerequisite = insertNode(section, 1);
        UUID active = insertNode(section, 2);
        UUID deleted = insertNode(section, 3);
        jdbc.update(EDGE_INSERT, UUID.randomUUID(), active, prerequisite, null);
        jdbc.update(EDGE_INSERT, UUID.randomUUID(), deleted, prerequisite,
                Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
        var before = jdbc.queryForList("SELECT * FROM node_prerequisite ORDER BY id");

        migrateTo("99");

        assertReverseIndex();
        assertThat(jdbc.queryForList("SELECT * FROM node_prerequisite ORDER BY id")).isEqualTo(before);
        assertThatThrownBy(() -> jdbc.update(EDGE_INSERT, UUID.randomUUID(), deleted, prerequisite, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE node_prerequisite SET deleted_at = NULL WHERE node_id = ?", deleted);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM node_prerequisite "
                + "WHERE prerequisite_node_id = ? AND deleted_at IS NULL", Integer.class, prerequisite)).isEqualTo(2);
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private void assertReverseIndex() {
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.index_columns "
                + "WHERE table_name = 'node_prerequisite' AND index_name = 'idx_node_prerequisite_prerequisite' "
                + "ORDER BY ordinal_position", String.class)).containsExactly("prerequisite_node_id");
    }

    private UUID insertSection() {
        UUID roadmap = UUID.randomUUID();
        UUID section = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, TRUE, 'Index migration')",
                roadmap, UUID.randomUUID(), TestOrganization.ID);
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', 1, CURRENT_TIMESTAMP)", section, roadmap);
        return section;
    }

    private UUID insertNode(UUID section, int order) {
        UUID node = UUID.randomUUID();
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, created_at) "
                + "VALUES (?, ?, 'CONTENT', 'Reading', ?, CURRENT_TIMESTAMP)", node, section, order);
        return node;
    }
}

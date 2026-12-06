package com.utn.tpi.roadmap;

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

/** V117 preserves historical deletions and stores only explicit section-deletion provenance. */
class PrerequisiteDeletionMigrationTest {
    private SingleConnectionDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepareDatabase() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:prerequisite-deletion-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void close() {
        dataSource.destroy();
    }

    @Test
    void freshSchemaMigratesAndValidates() {
        Flyway flyway = flyway("117");
        flyway.migrate();
        flyway.validate();
        assertThat(jdbc.queryForObject("SELECT COUNT(deleted_with_section_id) FROM node_prerequisite", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(deleted_with_section_id) FROM section_prerequisite", Long.class))
                .isZero();
    }

    @Test
    void upgradeKeepsHistoricalEdgesDeletedWithoutGuessingTheirOrigin() {
        flyway("113").migrate();
        UUID roadmap = UUID.randomUUID();
        UUID firstSection = UUID.randomUUID();
        UUID secondSection = UUID.randomUUID();
        UUID firstNode = UUID.randomUUID();
        UUID secondNode = UUID.randomUUID();
        UUID nodeEdge = UUID.randomUUID();
        UUID sectionEdge = UUID.randomUUID();
        Instant deletedAt = Instant.parse("2026-10-01T12:00:00Z");
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, TRUE, 'Migration')",
                roadmap, UUID.randomUUID(), UUID.randomUUID());
        insertSection(firstSection, roadmap, 1);
        insertSection(secondSection, roadmap, 2);
        insertNode(firstNode, firstSection);
        insertNode(secondNode, secondSection);
        jdbc.update("INSERT INTO node_prerequisite (id, node_id, prerequisite_node_id, created_at, deleted_at) "
                + "VALUES (?, ?, ?, CURRENT_TIMESTAMP, ?)", nodeEdge, firstNode, secondNode, Timestamp.from(deletedAt));
        jdbc.update("INSERT INTO section_prerequisite (id, section_id, prerequisite_section_id, created_at, deleted_at) "
                + "VALUES (?, ?, ?, CURRENT_TIMESTAMP, ?)", sectionEdge, firstSection, secondSection,
                Timestamp.from(deletedAt));

        flyway("113").migrate();
        flyway("117").migrate();
        flyway("117").validate();

        assertHistoricalDeletion("node_prerequisite", nodeEdge, deletedAt);
        assertHistoricalDeletion("section_prerequisite", sectionEdge, deletedAt);
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE node_prerequisite SET deleted_with_section_id = ? WHERE id = ?", UUID.randomUUID(), nodeEdge))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE node_prerequisite SET deleted_with_section_id = ? WHERE id = ?", firstSection, nodeEdge);
        assertThat(jdbc.queryForObject("SELECT deleted_with_section_id FROM node_prerequisite WHERE id = ?",
                UUID.class, nodeEdge)).isEqualTo(firstSection);
    }

    private void assertHistoricalDeletion(String table, UUID id, Instant deletedAt) {
        assertThat(jdbc.queryForObject("SELECT deleted_with_section_id FROM " + table + " WHERE id = ?",
                UUID.class, id)).isNull();
        Instant actualDeletedAt = jdbc.queryForObject("SELECT deleted_at FROM " + table + " WHERE id = ?",
                (rs, row) -> rs.getTimestamp(1).toInstant(), id);
        assertThat(actualDeletedAt).isEqualTo(deletedAt);
    }

    private void insertSection(UUID id, UUID roadmap, int order) {
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', ?, CURRENT_TIMESTAMP)", id, roadmap, order);
    }

    private void insertNode(UUID id, UUID section) {
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, mandatory, lives_policy, created_at) "
                + "VALUES (?, ?, 'CONTENT', 'Reading', 1, FALSE, 'STANDARD', CURRENT_TIMESTAMP)", id, section);
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration", "classpath:db/migration-vendor/h2").target(target).load();
    }
}

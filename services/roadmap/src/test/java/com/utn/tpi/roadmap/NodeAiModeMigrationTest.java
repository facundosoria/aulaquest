package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V104 backfills {@code ai_mode} on a database that already has nodes and keeps the AI settings coherent. */
class NodeAiModeMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private static final String SELECT_MODE = "SELECT ai_mode FROM node WHERE id = ?";

    private static final String SELECT_LEVEL = "SELECT agent_level FROM node WHERE id = ?";

    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbc;

    private UUID section;

    @BeforeEach
    void migrateToV101() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:v104-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
        migrateTo("101");
        section = insertSection();
    }

    @AfterEach
    void close() {
        dataSource.destroy();
    }

    @Test
    void nodesThatUseTheAiBecomeTutorAndEverythingElseStaysNull() {
        UUID uses = insertNode("TRUE");
        UUID off = insertNode("FALSE");
        UUID inherits = insertNode("NULL");

        migrateTo("104");

        assertThat(jdbc.queryForObject(SELECT_MODE, String.class, uses)).isEqualTo("TUTOR");
        assertThat(jdbc.queryForObject(SELECT_MODE, String.class, off)).isNull();
        assertThat(jdbc.queryForObject(SELECT_MODE, String.class, inherits)).isNull();
        assertThat(jdbc.queryForObject(SELECT_LEVEL, String.class, uses)).isNull();
    }

    @Test
    void theCheckRejectsIncoherentSettings() {
        migrateTo("104");
        UUID off = insertNode("FALSE");
        UUID inherits = insertNode("NULL");
        UUID uses = insertNode("TRUE");

        assertRejected("UPDATE node SET ai_mode = 'TUTOR' WHERE id = ?", off);
        assertRejected("UPDATE node SET ai_mode = 'TUTOR' WHERE id = ?", inherits);
        assertRejected("UPDATE node SET ai_mode = 'AGENT' WHERE id = ?", uses);
        assertRejected("UPDATE node SET ai_mode = 'TUTOR', agent_level = 'ASSISTED' WHERE id = ?", uses);
        assertRejected("UPDATE node SET ai_mode = 'COPILOT' WHERE id = ?", uses);
        assertRejected("UPDATE node SET agent_level = 'ASSISTED' WHERE id = ?", uses);
        assertRejected("UPDATE node SET ai_mode = 'AGENT', agent_level = 'FULL' WHERE id = ?", uses);

        jdbc.update("UPDATE node SET ai_mode = 'AGENT', agent_level = 'AGENTIC' WHERE id = ?", uses);
        assertThat(jdbc.queryForObject(SELECT_LEVEL, String.class, uses)).isEqualTo("AGENTIC");
    }

    private void assertRejected(String sql, UUID node) {
        assertThatThrownBy(() -> jdbc.update(sql, node)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private UUID insertSection() {
        UUID roadmap = UUID.randomUUID();
        UUID created = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, "
                + "name) VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, TRUE, 'Ai mode migration')",
                roadmap, UUID.randomUUID(), TestOrganization.ID);
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', 1, CURRENT_TIMESTAMP)", created, roadmap);
        return created;
    }

    private UUID insertNode(String usesAi) {
        UUID node = UUID.randomUUID();
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, created_at, uses_ai) "
                + "VALUES (?, ?, 'CONTENT', 'Node', 1, CURRENT_TIMESTAMP, " + usesAi + ")", node, section);
        return node;
    }
}

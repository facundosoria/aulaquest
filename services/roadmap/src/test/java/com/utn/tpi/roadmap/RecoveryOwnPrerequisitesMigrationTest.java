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
 * V119 da de baja los prerrequisitos propios de los nodos de recuperación de vida (aristas planas
 * y árbol de reglas) y deja intactos los de los demás nodos y las aristas que exigen a una
 * recuperación.
 */
class RecoveryOwnPrerequisitesMigrationTest {

    private static final String[] LOCATIONS = {"classpath:db/migration", "classpath:db/migration-vendor/h2"};

    private SingleConnectionDataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void openDatabase() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:recovery-own-prerequisites-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    @Test
    void dropsOnlyThePrerequisitesOwnedByRecoveryNodes() {
        migrateTo("118");
        UUID course = UUID.randomUUID();
        UUID section = insertSection(course);
        UUID required = insertNode(section, 1, "STANDARD");
        UUID standard = insertNode(section, 2, "STANDARD");
        UUID recovery = insertNode(section, 3, "RECOVERY");
        insertEdge(standard, required);
        insertEdge(recovery, required);
        UUID standardRule = insertRule(course, standard, required);
        UUID recoveryRule = insertRule(course, recovery, required);

        migrateTo("119");

        assertThat(activeEdgesOf(standard)).isEqualTo(1);
        assertThat(activeEdgesOf(recovery)).isZero();
        assertThat(isActiveGroup(standardRule)).isTrue();
        assertThat(isActiveGroup(recoveryRule)).isFalse();
        assertThat(activeOperandsOf(standardRule)).isEqualTo(1);
        assertThat(activeOperandsOf(recoveryRule)).isZero();
        // La baja no pasa por el listener del grafo: la migración deja la marca para Neo4j.
        assertThat(isMarkedForGraphSync(section)).isTrue();
    }

    @Test
    void keepsAnEdgeWhereTheRecoveryNodeIsThePrerequisite() {
        migrateTo("118");
        UUID section = insertSection(UUID.randomUUID());
        UUID recovery = insertNode(section, 1, "RECOVERY");
        UUID dependent = insertNode(section, 2, "STANDARD");
        insertEdge(dependent, recovery);

        migrateTo("119");

        assertThat(activeEdgesOf(dependent)).isEqualTo(1);
        // Nada cambió en este roadmap: no hace falta copiarlo a Neo4j.
        assertThat(isMarkedForGraphSync(section)).isFalse();
    }

    private boolean isMarkedForGraphSync(UUID section) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM graph_sync_pending WHERE roadmap_id = "
                + "(SELECT roadmap_id FROM section WHERE id = ?)", Integer.class, section) > 0;
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations(LOCATIONS).target(version).load().migrate();
    }

    private UUID insertSection(UUID course) {
        UUID roadmap = UUID.randomUUID();
        UUID section = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, TRUE, 'Recovery migration')",
                roadmap, course, TestOrganization.ID);
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', 1, CURRENT_TIMESTAMP)", section, roadmap);
        return section;
    }

    private UUID insertNode(UUID section, int order, String livesPolicy) {
        UUID node = UUID.randomUUID();
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, lives_policy, created_at) "
                + "VALUES (?, ?, 'PRACTICAL_CHALLENGE', ?, ?, ?, CURRENT_TIMESTAMP)",
                node, section, "n-" + order, order, livesPolicy);
        return node;
    }

    private void insertEdge(UUID owner, UUID prerequisite) {
        jdbc.update("INSERT INTO node_prerequisite (id, node_id, prerequisite_node_id, created_at) "
                + "VALUES (?, ?, ?, CURRENT_TIMESTAMP)", UUID.randomUUID(), owner, prerequisite);
    }

    private UUID insertRule(UUID course, UUID owner, UUID leaf) {
        UUID group = UUID.randomUUID();
        jdbc.update("INSERT INTO unlock_rule_group (id, course_cohort_id, owner_id, owner_type, op, sort_order, "
                + "created_at) VALUES (?, ?, ?, 'NODE', 'AND', 0, CURRENT_TIMESTAMP)", group, course, owner);
        jdbc.update("INSERT INTO unlock_rule_operand (id, course_cohort_id, group_id, element_id, sort_order, "
                + "element_type, created_at) VALUES (?, ?, ?, ?, 0, 'NODE', CURRENT_TIMESTAMP)",
                UUID.randomUUID(), course, group, leaf);
        return group;
    }

    private int activeEdgesOf(UUID owner) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM node_prerequisite WHERE node_id = ? AND deleted_at IS NULL",
                Integer.class, owner);
    }

    private boolean isActiveGroup(UUID group) {
        return jdbc.queryForObject("SELECT deleted_at IS NULL FROM unlock_rule_group WHERE id = ?",
                Boolean.class, group);
    }

    private int activeOperandsOf(UUID group) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM unlock_rule_operand WHERE group_id = ? AND deleted_at IS NULL",
                Integer.class, group);
    }
}

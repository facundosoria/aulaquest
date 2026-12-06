package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies {@code db/manual/US9464__goals_schema.sql} against a real PostgreSQL
 * 16 instance (US-9464 T05): executes the script twice to prove idempotence,
 * runs Hibernate 6 {@code hbm2ddl.auto=validate} against the resulting tables,
 * compares their catalog with the one Hibernate 6 generates for the same
 * entities in a separate schema (accepting the extra physical foreign key
 * {@code fk_goal_contribution_goal} that Hibernate does not declare for decoupled
 * entities), and asserts that the CA3 unique constraints, CA5 amount CHECKs,
 * enum CHECKs, and foreign key referential integrity are enforced by PostgreSQL.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US9464__goals_schema.sql execution and Hibernate validation on PostgreSQL")
class GoalSchemaSqlPostgresTest {

    private static final String ORG = TestOrganizations.ORG_A.toString();

    private static final String SCRIPT_PATH = "db/manual/US9464__goals_schema.sql";

    private static final String SCRIPT_SCHEMA = "public";

    private static final String HIBERNATE_SCHEMA = "hbm";

    private static final List<String> TABLES =
            List.of("goal", "goal_contribution", "goal_contribution_request");

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    @DisplayName("Script is idempotent on PostgreSQL, passes Hibernate ddl-auto=validate, and enforces CHECK/UNIQUE/FK constraints")
    void scriptExecutesIdempotentlyValidatesWithHibernateAndEnforcesConstraints() throws Exception {
        String sql = new String(
                new ClassPathResource(SCRIPT_PATH).getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);

        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement stmt = conn.createStatement()) {

            // First execution creates the schema; second execution proves idempotency.
            assertDoesNotThrow(() -> stmt.execute(sql));
            assertDoesNotThrow(() -> stmt.execute(sql));

            // Prove Hibernate 6 validates the entities against the script-created schema.
            validateEntitiesWithHibernate();

            // validate ignores nullability, lengths and defaults: compare the full catalog
            // with the one Hibernate 6 generates for the same entities.
            stmt.execute("CREATE SCHEMA " + HIBERNATE_SCHEMA);
            createEntitiesWithHibernate();
            for (String table : TABLES) {
                Map<String, String> scriptColumns = describeColumns(conn, SCRIPT_SCHEMA, table);
                assertFalse(scriptColumns.isEmpty(), "Script did not create " + table);
                assertEquals(describeColumns(conn, HIBERNATE_SCHEMA, table), scriptColumns,
                        "Columns of " + table + " differ from the Hibernate-generated ones");
                assertEquals(describeIndexes(conn, HIBERNATE_SCHEMA, table),
                        describeIndexes(conn, SCRIPT_SCHEMA, table),
                        "Primary key, unique constraints or indexes of " + table
                                + " differ from the Hibernate-generated ones");
            }

            // Hibernate generates decoupled entities without @ManyToOne, so HIBERNATE_SCHEMA has no FKs.
            // SCRIPT_SCHEMA declares the physical FK fk_goal_contribution_goal on goal_contribution(goal_id) -> goal(id).
            assertTrue(describeForeignKeys(conn, HIBERNATE_SCHEMA, "goal_contribution").isEmpty(),
                    "Hibernate schema should have no foreign keys for decoupled entities");
            assertTrue(hasForeignKey(conn, SCRIPT_SCHEMA, "goal_contribution", "fk_goal_contribution_goal"),
                    "Script schema must declare fk_goal_contribution_goal");

            // Verify valid insert and CA5 / enum CHECK enforcement on goal.
            UUID ref = UUID.randomUUID();
            stmt.execute("""
                    INSERT INTO goal (
                        organization_id, goal_ref, course_id, professor_id, title, benefit_type,
                        target_amount, committed_amount, confirmed_amount, contributors_count,
                        contribution_mode, on_failure, closes_at, status, version, deleted,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'COURSE_1', 'PROF_1', 'Meta valida', 'EXTERNAL',
                        500.00, 200.00, 100.00, 2,
                        'FREE', 'REFUND', TIMESTAMP '2026-12-01 23:59:00', 'OPEN', 0, false,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, ref));

            // Duplicate goal_ref rejected by uk_goal_goal_ref.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal (
                        organization_id, goal_ref, course_id, professor_id, title, benefit_type,
                        target_amount, committed_amount, confirmed_amount, contributors_count,
                        contribution_mode, on_failure, closes_at, status, version, deleted,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'COURSE_1', 'PROF_1', 'Meta duplicada', 'EXTERNAL',
                        500.00, 0.00, 0.00, 0,
                        'FREE', 'REFUND', TIMESTAMP '2026-12-01 23:59:00', 'OPEN', 0, false,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, ref)));

            // Broken CA5 invariant (confirmed_amount > committed_amount) rejected by chk_goal_amounts_order.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal (
                        organization_id, goal_ref, course_id, professor_id, title, benefit_type,
                        target_amount, committed_amount, confirmed_amount, contributors_count,
                        contribution_mode, on_failure, closes_at, status, version, deleted,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'COURSE_1', 'PROF_1', 'Meta invalida', 'EXTERNAL',
                        500.00, 100.00, 200.00, 0,
                        'FREE', 'REFUND', TIMESTAMP '2026-12-01 23:59:00', 'OPEN', 0, false,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, UUID.randomUUID())));

            // Broken enum value rejected by chk_goal_status.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal (
                        organization_id, goal_ref, course_id, professor_id, title, benefit_type,
                        target_amount, committed_amount, confirmed_amount, contributors_count,
                        contribution_mode, on_failure, closes_at, status, version, deleted,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'COURSE_1', 'PROF_1', 'Estado invalido', 'EXTERNAL',
                        500.00, 0.00, 0.00, 0,
                        'FREE', 'REFUND', TIMESTAMP '2026-12-01 23:59:00', 'UNKNOWN_STATUS', 0, false,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, UUID.randomUUID())));

            // Non-existent goal_id rejected on goal_contribution by fk_goal_contribution_goal.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal_contribution (
                        organization_id, goal_id, student_id, confirmed_amount, pending_amount,
                        status, item_status, version, created_at, updated_at
                    ) VALUES (
                        '%s', 999999, 'STUDENT_FK_TEST', 0.00, 0.00,
                        'HOLD_REQUESTED', 'NOT_APPLICABLE', 0,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG)));

            // Valid insert into goal_contribution referencing goal 1.
            stmt.execute("""
                    INSERT INTO goal_contribution (
                        organization_id, goal_id, student_id, confirmed_amount, pending_amount,
                        status, item_status, version, created_at, updated_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_1', 100.00, 0.00,
                        'HELD', 'NOT_APPLICABLE', 0,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG));

            // Duplicate (goal_id, student_id) rejected by uk_goal_contribution_goal_student.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal_contribution (
                        organization_id, goal_id, student_id, confirmed_amount, pending_amount,
                        status, item_status, version, created_at, updated_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_1', 50.00, 0.00,
                        'HELD', 'NOT_APPLICABLE', 0,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG)));

            // Negative pending_amount rejected on goal_contribution by chk_goal_contribution_amounts_non_negative.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal_contribution (
                        organization_id, goal_id, student_id, confirmed_amount, pending_amount,
                        status, item_status, version, created_at, updated_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_2', 0.00, -5.00,
                        'HOLD_REQUESTED', 'NOT_APPLICABLE', 0,
                        TIMESTAMP '2026-10-16 10:00:00', TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG)));

            // Valid insert into goal_contribution_request.
            stmt.execute("""
                    INSERT INTO goal_contribution_request (
                        organization_id, goal_id, student_id, idempotency_key, request_fingerprint,
                        contribution_id, requested_amount, effective_amount, created_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_1', 'idem-1', '%s',
                        1, 100.00, 100.00, TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, "a".repeat(64)));

            // Duplicate (student_id, idempotency_key) rejected by uk_goal_contribution_request_student_idempotency_key.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal_contribution_request (
                        organization_id, goal_id, student_id, idempotency_key, request_fingerprint,
                        contribution_id, requested_amount, effective_amount, created_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_1', 'idem-1', '%s',
                        1, 100.00, 100.00, TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, "b".repeat(64))));

            // Non-positive effective_amount rejected on goal_contribution_request.
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal_contribution_request (
                        organization_id, goal_id, student_id, idempotency_key, request_fingerprint,
                        contribution_id, effective_amount, created_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_1', 'idem-2', '%s',
                        1, -1.00, TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, "c".repeat(64))));
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO goal_contribution_request (
                        organization_id, goal_id, student_id, idempotency_key, request_fingerprint,
                        contribution_id, effective_amount, created_at
                    ) VALUES (
                        '%s', 1, 'STUDENT_1', 'idem-zero', '%s',
                        1, 0.00, TIMESTAMP '2026-10-16 10:00:00'
                    )
                    """.formatted(ORG, "d".repeat(64))));
        }
    }

    private void validateEntitiesWithHibernate() {
        bootHibernate(new StandardServiceRegistryBuilder()
                .applySetting("hibernate.hbm2ddl.auto", "validate"));
    }

    private void createEntitiesWithHibernate() {
        bootHibernate(new StandardServiceRegistryBuilder()
                .applySetting("hibernate.default_schema", HIBERNATE_SCHEMA)
                .applySetting("hibernate.hbm2ddl.auto", "create"));
    }

    private void bootHibernate(StandardServiceRegistryBuilder builder) {
        StandardServiceRegistry registry = builder
                .applySetting("hibernate.connection.url", POSTGRES.getJdbcUrl())
                .applySetting("hibernate.connection.username", POSTGRES.getUsername())
                .applySetting("hibernate.connection.password", POSTGRES.getPassword())
                .build();
        try (SessionFactory sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(GoalEntity.class)
                .addAnnotatedClass(GoalContributionEntity.class)
                .addAnnotatedClass(GoalContributionRequestEntity.class)
                .buildMetadata()
                .buildSessionFactory()) {
            assertTrue(sessionFactory.isOpen());
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private Map<String, String> describeColumns(Connection conn, String schema, String table)
            throws SQLException {
        String query = """
                SELECT column_name, data_type, character_maximum_length, datetime_precision,
                       is_nullable, is_identity, identity_generation, column_default
                FROM information_schema.columns
                WHERE table_schema = ? AND table_name = ?
                """;
        Map<String, String> columns = new TreeMap<>();
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    columns.put(rs.getString("column_name"), String.join("|",
                            rs.getString("data_type"),
                            String.valueOf(rs.getObject("character_maximum_length")),
                            String.valueOf(rs.getObject("datetime_precision")),
                            rs.getString("is_nullable"),
                            rs.getString("is_identity"),
                            String.valueOf(rs.getString("identity_generation")),
                            String.valueOf(rs.getString("column_default"))));
                }
            }
        }
        return columns;
    }

    private Map<String, String> describeIndexes(Connection conn, String schema, String table)
            throws SQLException {
        String query = """
                SELECT i.relname AS index_name, ix.indisunique AS is_unique,
                       ix.indisprimary AS is_primary,
                       (SELECT string_agg(a.attname, ',' ORDER BY k.ord)
                        FROM unnest(ix.indkey) WITH ORDINALITY AS k(attnum, ord)
                        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = k.attnum)
                           AS index_columns
                FROM pg_index ix
                JOIN pg_class t ON t.oid = ix.indrelid
                JOIN pg_class i ON i.oid = ix.indexrelid
                JOIN pg_namespace n ON n.oid = t.relnamespace
                WHERE n.nspname = ? AND t.relname = ?
                """;
        Map<String, String> indexes = new TreeMap<>();
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    indexes.put(rs.getString("index_name"), String.join("|",
                            rs.getString("index_columns"),
                            String.valueOf(rs.getBoolean("is_unique")),
                            String.valueOf(rs.getBoolean("is_primary"))));
                }
            }
        }
        return indexes;
    }

    private Map<String, String> describeForeignKeys(Connection conn, String schema, String table)
            throws SQLException {
        String query = """
                SELECT con.conname, pg_get_constraintdef(con.oid) AS definition
                FROM pg_constraint con
                JOIN pg_class c ON c.oid = con.conrelid
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = ? AND c.relname = ? AND con.contype = 'f'
                """;
        Map<String, String> fks = new TreeMap<>();
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    fks.put(rs.getString("conname"), rs.getString("definition"));
                }
            }
        }
        return fks;
    }

    private boolean hasForeignKey(Connection conn, String schema, String table, String fkName)
            throws SQLException {
        String query = """
                SELECT 1
                FROM pg_constraint con
                JOIN pg_class c ON c.oid = con.conrelid
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = ? AND c.relname = ? AND con.conname = ? AND con.contype = 'f'
                """;
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            ps.setString(3, fkName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}

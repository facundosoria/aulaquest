package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * V135 gives every version that allows the LLM the exam ceiling it already had in practice
 * (SOCRATIC_TUTOR) and leaves the other versions without one.
 */
@Testcontainers
class AiCeilingMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("ai_ceiling_it")
            .withUsername("challenge")
            .withPassword("challenge");

    private static PGSimpleDataSource dataSource() {
        PGSimpleDataSource datasource = new PGSimpleDataSource();
        datasource.setUrl(postgres.getJdbcUrl());
        datasource.setUser(postgres.getUsername());
        datasource.setPassword(postgres.getPassword());
        return datasource;
    }

    @BeforeEach
    void startFromAnEmptySchema() {
        Flyway.configure().dataSource(dataSource()).cleanDisabled(false).load().clean();
    }

    @Test
    void theBackfillSetsTheCeilingOnlyWhereTheLlmIsAllowed() throws Exception {
        Flyway.configure().dataSource(dataSource())
                .target(MigrationVersion.fromVersion("116")).load().migrate();

        UUID allowed = insertVersion(true);
        UUID denied = insertVersion(false);

        Flyway.configure().dataSource(dataSource()).load().migrate();

        try (Connection connection = dataSource().getConnection()) {
            assertThat(ceiling(connection, allowed)).isEqualTo("SOCRATIC_TUTOR");
            assertThat(ceiling(connection, denied)).isNull();
        }
    }

    @Test
    void v138BackfillsTheTutorModeFromTheCeilingAndLlmPermission() throws Exception {
        Flyway.configure().dataSource(dataSource())
                .target(MigrationVersion.fromVersion("136")).load().migrate();

        UUID agent = insertVersion(true);
        UUID none = insertVersion(true);
        UUID unset = insertVersion(true);
        UUID denied = insertVersion(false);
        try (Connection connection = dataSource().getConnection()) {
            execute(connection, "UPDATE challenge_version SET assessment_ai_ceiling = 'AGENT' WHERE id = ?", agent);
            execute(connection, "UPDATE challenge_version SET assessment_ai_ceiling = 'NONE' WHERE id = ?", none);
            execute(connection, "UPDATE challenge_version SET assessment_ai_ceiling = NULL WHERE id = ?", unset);
            execute(connection, "UPDATE challenge_version SET assessment_ai_ceiling = 'AGENT' WHERE id = ?", denied);
        }

        Flyway.configure().dataSource(dataSource()).load().migrate();

        try (Connection connection = dataSource().getConnection()) {
            assertThat(tutorMode(connection, agent)).isEqualTo("AGENT");
            assertThat(tutorMode(connection, none)).isNull();
            assertThat(llmAllowed(connection, none)).isFalse();
            assertThat(llmAllowed(connection, agent)).isTrue();
            assertThat(tutorMode(connection, unset)).isEqualTo("SOCRATIC_TUTOR");
            assertThat(tutorMode(connection, denied)).isNull();
        }
    }

    private static boolean llmAllowed(Connection connection, UUID versionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT llm_allowed FROM challenge_version WHERE id = ?")) {
            statement.setObject(1, versionId);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getBoolean(1);
            }
        }
    }

    private static String tutorMode(Connection connection, UUID versionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT tutor_mode FROM challenge_version WHERE id = ?")) {
            statement.setObject(1, versionId);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString(1);
            }
        }
    }

    private static UUID insertVersion(boolean llmAllowed) throws SQLException {
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        try (Connection connection = dataSource().getConnection()) {
            execute(connection,
                    "INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                            + "VALUES (?, ?, 'THEORETICAL', 'DRAFT', ?, ?)",
                    challenge, author, author, TestOrganizations.TEST_ORGANIZATION);
            execute(connection,
                    "INSERT INTO challenge_version (id, challenge_id, version_number, title, "
                            + "difficulty, created_by, llm_allowed) VALUES (?, ?, 1, 'Version', 'BASIC', ?, ?)",
                    version, challenge, author, llmAllowed);
        }
        return version;
    }

    private static String ceiling(Connection connection, UUID versionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT assessment_ai_ceiling FROM challenge_version WHERE id = ?")) {
            statement.setObject(1, versionId);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString(1);
            }
        }
    }

    private static void execute(Connection connection, String sql, Object... args) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < args.length; index++) {
                statement.setObject(index + 1, args[index]);
            }
            statement.executeUpdate();
        }
    }
}

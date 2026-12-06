package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Migrates an empty database and checks that the reporting tables are born organization-scoped:
 * the column is mandatory, has no default and no migration seeds an organization or a course.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the reporting organization scope of V150")
class ReportingOrganizationScopeMigrationIntegrationTest {

    private static final List<String> SCOPED_TABLES = List.of("ingested_event", "cohort_roster",
            "student_activity_summary", "student_challenge_outcome", "survey_summary", "survey_nps_summary",
            "alert_threshold", "alert", "report_template", "export_job");

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    @Test
    @DisplayName("organization_id is NOT NULL and has no DEFAULT in every scoped reporting table")
    void columns_organizationId_isMandatoryWithoutDefault() throws SQLException {
        // GIVEN / WHEN
        String sql = "SELECT table_name, is_nullable, column_default FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND column_name = 'organization_id' ORDER BY table_name";
        int checked = 0;
        try (Connection connection = open(); Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            // THEN
            while (rows.next()) {
                String table = rows.getString(1);
                if (SCOPED_TABLES.contains(table)) {
                    assertEquals("NO", rows.getString(2), table + " must require an organization");
                    assertNull(rows.getString(3), table + " must not default the organization");
                    checked++;
                }
            }
        }
        assertEquals(SCOPED_TABLES.size(), checked);
    }

    @Test
    @DisplayName("processed_event has no default organization either; only the catalogue may lack one")
    void processedEvent_organizationId_hasNoDefault() throws SQLException {
        // GIVEN / WHEN / THEN
        String sql = "SELECT column_default FROM information_schema.columns WHERE table_schema = 'reporting' "
                + "AND table_name = 'processed_event' AND column_name = 'organization_id'";
        try (Connection connection = open(); Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            assertNull(rows.getString(1));
        }
    }

    @Test
    @DisplayName("A row inserted without organization is rejected instead of landing in a default one")
    void insert_withoutOrganization_isRejected() throws SQLException {
        // GIVEN
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            // WHEN
            SQLException rejected = assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO reporting.cohort_roster (course_id, student_id) VALUES ('C-1', 's1')"));

            // THEN: 23502 is not_null_violation
            assertEquals("23502", rejected.getSQLState());
        }
    }

    @Test
    @DisplayName("A survey summary or NPS summary inserted without organization is rejected")
    void insert_surveyAggregateWithoutOrganization_isRejected() throws SQLException {
        // GIVEN: every other NOT NULL column of both tables has a default, so only the organization can fail
        List<String> inserts = List.of(
                "INSERT INTO reporting.survey_summary (course_id, dimension) VALUES ('C-1', 'COURSE')",
                "INSERT INTO reporting.survey_nps_summary (course_id) VALUES ('C-1')");
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            for (String insert : inserts) {
                // WHEN
                SQLException rejected = assertThrows(SQLException.class, () -> statement.executeUpdate(insert));

                // THEN: 23502 is not_null_violation
                assertEquals("23502", rejected.getSQLState(), insert);
            }
        }
    }

    @Test
    @DisplayName("Only the parameter catalogue may be processed without organization, once per consumer and event")
    void processedEvent_withoutOrganization_isRestrictedToTheCatalogue() throws SQLException {
        // GIVEN
        String insert = "INSERT INTO reporting.processed_event (consumer, event_id, event_type, source_topic) "
                + "VALUES ('c', '%s', '%s', 't')";
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            // WHEN the catalogue declaration is stored without organization
            statement.executeUpdate(String.format(insert, "e-1", "PARAMETER_CATALOG_DECLARED"));

            // THEN any other event type is rejected by the CHECK (23514 is check_violation)
            SQLException otherType = assertThrows(SQLException.class,
                    () -> statement.executeUpdate(String.format(insert, "e-2", "CHALLENGE_COMPLETED")));
            assertEquals("23514", otherType.getSQLState());

            // AND the same catalogue event twice is rejected by the unique index (23505)
            SQLException duplicate = assertThrows(SQLException.class,
                    () -> statement.executeUpdate(String.format(insert, "e-1", "PARAMETER_CATALOG_DECLARED")));
            assertEquals("23505", duplicate.getSQLState());
        }
    }

    @Test
    @DisplayName("No migration seeds an organization or a course association")
    void tables_afterMigration_areEmpty() throws SQLException {
        // GIVEN / WHEN / THEN
        for (String table : List.of("organization_status", "course_organization")) {
            try (Connection connection = open(); Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("SELECT count(*) FROM reporting." + table)) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1), table + " must start empty");
            }
        }
    }

    private static Connection open() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}

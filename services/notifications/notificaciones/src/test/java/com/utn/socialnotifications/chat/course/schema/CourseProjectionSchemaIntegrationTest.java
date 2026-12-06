package com.utn.socialnotifications.chat.course.schema;

import com.utn.socialnotifications.support.Organizations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Verifies the projection schema (HU3/12, T03) against a real PostgreSQL: that the migration chain
 * creates the three tables from an empty database and that the invariants it declares are enforced
 * by the database, not only by code.
 *
 * <p>Runs Flyway directly instead of booting the application, so a mismatch between the schema and
 * the entities is reported by the test that covers it rather than turning every assertion here red.
 */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("HU3/12 / T03 — Course projection schema")
class CourseProjectionSchemaIntegrationTest {

    /** Empty PostgreSQL the whole chain is applied to. */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** JDBC access to the migrated schema. */
    private JdbcTemplate jdbc;

    @BeforeAll
    void migrateFromAnEmptyDatabase() {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
        final String baseUrl = POSTGRES.getJdbcUrl();
        final String url = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=chat";
        final DriverManagerDataSource dataSource =
                new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        dataSource.setDriverClassName(POSTGRES.getDriverClassName());
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("chat")
                .defaultSchema("chat")
                .createSchemas(true)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    @DisplayName("The three projection tables are created")
    void theProjectionTablesAreCreated() {
        assertThat(tableNames()).contains(
                "course_projection",
                "course_membership_projection",
                "chat_course_processed_event");
    }

    @Test
    @DisplayName("An unknown course status is rejected")
    void anUnknownStatusIsRejected() {
        assertThatThrownBy(() -> insertCourse("BOGUS"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("A role that is not a course role is rejected")
    void aPlatformRoleIsRejected() {
        final UUID courseId = insertCourse("ACTIVE");
        assertThatThrownBy(() -> insertMembership(courseId, UUID.randomUUID(), "ADMIN"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("A second row for the same course and user is rejected")
    void aDuplicateMembershipIsRejected() {
        final UUID courseId = insertCourse("ACTIVE");
        final UUID userId = UUID.randomUUID();
        insertMembership(courseId, userId, "STUDENT");

        assertThatThrownBy(() -> insertMembership(courseId, userId, "STUDENT"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("The same event cannot be recorded twice")
    void theSameEventCannotBeRecordedTwice() {
        final UUID eventId = UUID.randomUUID();
        insertProcessedEvent(eventId);

        assertThatThrownBy(() -> insertProcessedEvent(eventId))
                .isInstanceOf(DataAccessException.class);
    }

    private List<String> tableNames() {
        return jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'chat'",
                String.class);
    }

    private UUID insertCourse(final String status) {
        final UUID courseId = UUID.randomUUID();
        jdbc.update("INSERT INTO course_projection (course_id, organization_id, status, updated_at) "
                        + "VALUES (?, ?, ?, ?)",
                courseId, Organizations.ORG_A, status, OffsetDateTime.now(ZoneOffset.UTC));
        return courseId;
    }

    private void insertMembership(final UUID courseId, final UUID userId, final String role) {
        jdbc.update("INSERT INTO course_membership_projection "
                        + "(course_id, user_id, role, active, updated_at) VALUES (?, ?, ?, TRUE, ?)",
                courseId, userId, role, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void insertProcessedEvent(final UUID eventId) {
        jdbc.update("INSERT INTO chat_course_processed_event (event_id, processed_at) VALUES (?, ?)",
                eventId, OffsetDateTime.now(ZoneOffset.UTC));
    }
}

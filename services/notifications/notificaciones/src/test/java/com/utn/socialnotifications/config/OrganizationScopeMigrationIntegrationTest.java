package com.utn.socialnotifications.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Applies every migration to an empty database, which is how a volume starts, and checks the
 * organization scope of V118-V121: no column keeps a default, a row without organization is
 * rejected, and a child row takes the organization of its parent. {@code course_alert_rule}, dropped
 * by V88, must not be touched.
 */
@Testcontainers(disabledWithoutDocker = true)
class OrganizationScopeMigrationIntegrationTest {

    private static final UUID COURSE = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_COURSE = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID ADMIN = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static final String INSERT_COURSE =
            "INSERT INTO course_projection (course_id, organization_id, status, updated_at)"
                    + " VALUES (?, ?, 'ACTIVE', now())";
    private static final String INSERT_GROUP_WITHOUT_ORGANIZATION =
            "INSERT INTO course_external_group (course_id, updated_at, updated_by) VALUES (?, now(), ?)";

    @Test
    void theScopeMigrationsApplyOnAnEmptyDatabaseAndLeaveNoDefaultOrganization() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")) {
            postgres.start();
            final DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            dataSource.setDriverClassName(postgres.getDriverClassName());

            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            final JdbcTemplate jdbc = new JdbcTemplate(dataSource);

            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success",
                    Integer.class)).isGreaterThanOrEqualTo(121);
            assertThat(jdbc.queryForObject("SELECT to_regclass('course_alert_rule')::text", String.class)).isNull();

            final List<String> organizationColumns = jdbc.queryForList(
                    "SELECT table_name FROM information_schema.columns"
                            + " WHERE table_schema = 'public' AND column_name = 'organization_id'", String.class);
            assertThat(organizationColumns).isNotEmpty();
            // mail_log is the one exception: a platform account sends mail without organization.
            assertThat(jdbc.queryForList(
                    "SELECT table_name FROM information_schema.columns"
                            + " WHERE table_schema = 'public' AND column_name = 'organization_id'"
                            + " AND (column_default IS NOT NULL OR is_nullable = 'YES')", String.class))
                    .containsExactly("mail_log");
            assertThat(jdbc.queryForObject(
                    "SELECT column_default IS NULL FROM information_schema.columns"
                            + " WHERE table_name = 'mail_log' AND column_name = 'organization_id'", Boolean.class))
                    .isTrue();

            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO course_projection (course_id, status, updated_at) VALUES (?, 'ACTIVE', now())",
                    COURSE)).isInstanceOf(DataIntegrityViolationException.class);

            jdbc.update(INSERT_COURSE, COURSE, Organizations.ORG_A);
            jdbc.update(INSERT_GROUP_WITHOUT_ORGANIZATION, COURSE, ADMIN);
            assertThat(jdbc.queryForObject("SELECT organization_id FROM course_external_group WHERE course_id = ?",
                    UUID.class, COURSE)).isEqualTo(Organizations.ORG_A);

            assertThatThrownBy(() -> jdbc.update(INSERT_GROUP_WITHOUT_ORGANIZATION, OTHER_COURSE, ADMIN))
                    .isInstanceOf(DataIntegrityViolationException.class);

            jdbc.update("INSERT INTO course_external_group (course_id, organization_id, updated_at, updated_by)"
                    + " VALUES (?, ?, now(), ?)", OTHER_COURSE, Organizations.ORG_B, ADMIN);
            assertThat(jdbc.queryForObject("SELECT organization_id FROM course_external_group WHERE course_id = ?",
                    UUID.class, OTHER_COURSE)).isEqualTo(Organizations.ORG_B);
        }
    }

    @Test
    void theScopeMigrationsStopWithAClearMessageOnADatabaseThatHasRows() {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")) {
            postgres.start();
            final DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            dataSource.setDriverClassName(postgres.getDriverClassName());
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("117").load()
                    .migrate();
            final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.update("INSERT INTO course_projection (course_id, status, updated_at) VALUES (?, 'ACTIVE', now())",
                    COURSE);

            assertThatThrownBy(() -> Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .load().migrate())
                    .hasMessageContaining("V118-V121 need an empty database")
                    .hasMessageContaining("course_projection");
            assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success",
                    Integer.class)).isEqualTo(117);
        }
    }
}

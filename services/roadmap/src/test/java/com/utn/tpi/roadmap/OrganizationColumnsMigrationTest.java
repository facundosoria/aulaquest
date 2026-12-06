package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Schema built from scratch: organization is never defaulted and a row cannot be written without it. */
class OrganizationColumnsMigrationTest {

    private JdbcTemplate jdbc;

    @BeforeEach
    void migrateAnEmptySchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:org-columns-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration", "classpath:db/migration-vendor/h2").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @ParameterizedTest
    @ValueSource(strings = {"outbox_event", "student_mandatory_availability", "roadmap", "course_settings",
            "course_mentor", "student_course", "xp_movement", "badge_award", "daily_activity", "student_avatar",
            "completed_node", "content_reading", "node_unlock", "node_edit_log", "student_global_avatar", "professor_character"})
    void organizationColumnIsRequiredAndHasNoDefault(String table) {
        List<String> nullableAndDefault = jdbc.query("SELECT is_nullable, column_default "
                        + "FROM information_schema.columns WHERE table_name = ? AND column_name = 'organization_id'",
                (resultSet, row) -> resultSet.getString(1) + "|" + resultSet.getString(2), table);

        assertThat(nullableAndDefault).containsExactly("NO|null");
    }

    @Test
    void badgeOrganizationHasNoDefaultAndOnlySystemBadgesMayOmitIt() {
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns "
                + "WHERE table_name = 'badge' AND column_name = 'organization_id'", String.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM badge WHERE organization_id IS NOT NULL",
                Integer.class)).isZero();

        assertThatThrownBy(() -> insertBadge("TEACHER", null)).isInstanceOf(DataIntegrityViolationException.class);
        insertBadge("TEACHER", TestOrganization.ID);
        insertBadge("SYSTEM", null);
    }

    private void insertBadge(String origin, UUID organizationId) {
        jdbc.update("INSERT INTO badge (id, course_cohort_id, origin, type, name, icon_code, created_at, "
                        + "organization_id) VALUES (?, ?, ?, 'CROSS_CUTTING', 'Badge', 'star', CURRENT_TIMESTAMP, ?)",
                UUID.randomUUID(), "TEACHER".equals(origin) ? UUID.randomUUID() : null, origin, organizationId);
    }
}

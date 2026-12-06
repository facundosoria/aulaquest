package com.utn.tpi.roadmap;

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

/** Proves a fresh V113 schema and an upgrade from V112 that preserves existing chest settings. */
class ChestMinutesMigrationTest {
    private SingleConnectionDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepareDatabase() {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:chest-minutes-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void close() {
        dataSource.destroy();
    }

    @Test
    void freshDatabaseMigratesAndValidates() {
        var flyway = flyway("113");
        flyway.migrate();
        flyway.validate();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chest_config", Integer.class)).isZero();
    }

    @Test
    void upgradePreservesHoursAndAddsCompatibleDefaults() {
        flyway("112").migrate();
        UUID configId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO chest_config (id, organization_id, course_cohort_id, enabled,
                    reward_coins, cooldown_hours, jitter_percent, expiration_hours, created_at, updated_at)
                VALUES (?, ?, ?, TRUE, 5, 12, 25, NULL, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, configId, UUID.randomUUID(), UUID.randomUUID());
        flyway("113").migrate();
        var row = jdbc.queryForMap("SELECT * FROM chest_config WHERE id = ?", configId);
        assertThat(row.get("reward_coins")).isEqualTo(5);
        assertThat(row.get("cooldown_hours")).isEqualTo(12);
        assertThat(row.get("expiration_hours")).isNull();
        assertThat(row.get("cooldown_minutes")).isEqualTo(0);
        assertThat(row.get("expiration_minutes")).isEqualTo(0);
        assertThat(row.get("show_countdown")).isEqualTo(true);
        assertThatThrownBy(() -> jdbc.update("UPDATE chest_config SET cooldown_minutes = 60 WHERE id = ?", configId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE chest_config SET expiration_minutes = -1 WHERE id = ?", configId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration", "classpath:db/migration-vendor/h2").target(target).load();
    }
}

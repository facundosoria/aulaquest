package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V55 on real PostgreSQL, never H2: the TypeScript preset exists after the
 * migration, the Java presets are untouched, running the script again adds
 * nothing, and a database that already held the natural key ends the same as
 * a fresh one.
 */
@Testcontainers(disabledWithoutDocker = true)
class TypeScriptRubricPresetMigrationPostgresTest {

    private static final String PRESET = "typescript-correctness";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TypeScriptRubricPresetMigrationPostgresTest.class);

    private static JdbcTemplate migrated(String schema, String target) {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "&currentSchema=" + schema, POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + schema);
        Flyway.configure().dataSource(source).schemas(schema).locations("classpath:db/migration").target(target)
                .load().migrate();
        return jdbc;
    }

    private static String script() throws Exception {
        return new String(new ClassPathResource("db/migration/V55__typescript_rubric_preset.sql").getInputStream()
                .readAllBytes(), StandardCharsets.UTF_8);
    }

    private static Map<String, Object> preset(JdbcTemplate jdbc) {
        return jdbc.queryForMap("SELECT evaluation_profile_id, version, language, sandbox_image_id, is_active, "
                + "correctness_threshold, style_checks, owner_challenge_id FROM evaluation_profiles WHERE name = ?",
                PRESET);
    }

    private static List<Map<String, Object>> weights(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT w.dimension, w.weight FROM profile_dimension_weights w "
                + "JOIN evaluation_profiles p ON p.evaluation_profile_id = w.evaluation_profile_id "
                + "WHERE p.name = ? ORDER BY w.dimension", PRESET);
    }

    @Test
    void aFreshDatabaseHasThePresetWithOnlyCorrectnessWeighted() {
        JdbcTemplate jdbc = migrated("fresh", "latest");

        Map<String, Object> row = preset(jdbc);
        assertThat(row).containsEntry("language", "TYPESCRIPT").containsEntry("sandbox_image_id", "node-22-sandbox")
                .containsEntry("is_active", true).containsEntry("style_checks", "")
                .containsEntry("version", 1).containsEntry("owner_challenge_id", null);
        assertThat(((Number) row.get("correctness_threshold")).doubleValue()).isEqualTo(50.0);
        assertThat(weights(jdbc)).extracting(w -> w.get("dimension") + "=" + w.get("weight")).containsExactly(
                "COMPLEXITY=0", "CORRECTNESS=100", "PERFORMANCE=0", "STYLE=0");
    }

    @Test
    void theJavaPresetsAreUntouched() {
        JdbcTemplate jdbc = migrated("java_untouched", "latest");

        List<Map<String, Object>> java = jdbc.queryForList("SELECT name, language, style_checks, "
                + "correctness_threshold FROM evaluation_profiles WHERE language = 'JAVA' AND name IN "
                + "('introductory', 'advanced') ORDER BY name");
        assertThat(java).extracting(row -> row.get("name") + ":" + row.get("style_checks")).containsExactly(
                "advanced:NAMING,LONG_METHOD,DUPLICATE_LITERAL", "introductory:NAMING,LONG_METHOD,DUPLICATE_LITERAL");
    }

    @Test
    void runningTheScriptAgainAddsNothing() throws Exception {
        JdbcTemplate jdbc = migrated("rerun", "latest");
        Map<String, Object> before = preset(jdbc);

        jdbc.execute(script());
        jdbc.execute(script());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles WHERE name = ?", Integer.class,
                PRESET)).isEqualTo(1);
        assertThat(weights(jdbc)).hasSize(4);
        assertThat(preset(jdbc)).isEqualTo(before);
    }

    @Test
    void aDatabaseAlreadyAtV54UpgradesToV55LikeAFreshOne() {
        JdbcTemplate existing = migrated("existing", "54");
        assertThat(existing.queryForObject("SELECT count(*) FROM evaluation_profiles WHERE name = ?",
                Integer.class, PRESET)).isZero();
        assertThat(existing.queryForObject("SELECT max(version::integer) FROM flyway_schema_history "
                + "WHERE success", Integer.class)).isEqualTo(54);
        Flyway upgrade = Flyway.configure().dataSource(existing.getDataSource()).schemas("existing")
                .locations("classpath:db/migration").outOfOrder(false).target("55").load();
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
        upgrade.validate();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("55");
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        JdbcTemplate fresh = migrated("fresh_again", "latest");

        assertThat(preset(existing)).isEqualTo(preset(fresh));
        assertThat(weights(existing)).isEqualTo(weights(fresh));
    }

    @Test
    void aPresetAlreadyCreatedByHandWithTheSameNaturalKeyIsNotDuplicated() throws Exception {
        JdbcTemplate jdbc = migrated("by_hand", "54");
        jdbc.update("INSERT INTO evaluation_profiles (evaluation_profile_id, name, version, correctness_threshold, "
                + "language, sandbox_image_id, is_active, style_checks) VALUES "
                + "('11111111-1111-1111-1111-111111111111', ?, 1, 50, 'TYPESCRIPT', 'node-22-sandbox', true, '')",
                PRESET);

        jdbc.execute(script());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles WHERE name = ?", Integer.class,
                PRESET)).isEqualTo(1);
    }
}

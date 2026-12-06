package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Real V55 upgrade and repeatability of the JavaScript published preset. */
@Testcontainers(disabledWithoutDocker = true)
class JavaScriptRubricPresetMigrationPostgresTest {
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JavaScriptRubricPresetMigrationPostgresTest.class);

    @Test
    void v57AddsAnIdempotentJavaScriptPresetWithoutChangingEarlierProfiles() throws Exception {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("55").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        String historical = "SELECT p.*, w.dimension, w.weight FROM evaluation_profiles p "
                + "JOIN profile_dimension_weights w ON p.evaluation_profile_id = w.evaluation_profile_id "
                + "WHERE p.language <> 'JAVASCRIPT' ORDER BY p.name, w.dimension";
        var before = jdbc.queryForList(historical);

        Flyway upgrade = Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .outOfOrder(false).target("57").load();
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(2);
        upgrade.validate();
        String script = new String(new ClassPathResource("db/migration/V57__javascript_rubric_preset.sql")
                .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        jdbc.execute(script);

        assertThat(jdbc.queryForList(historical)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles "
                + "WHERE name = 'javascript-correctness' AND language = 'JAVASCRIPT' "
                + "AND version = 1 AND is_active = true AND style_checks = ''", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT w.dimension || '=' || w.weight AS value "
                + "FROM profile_dimension_weights w JOIN evaluation_profiles p "
                + "ON p.evaluation_profile_id = w.evaluation_profile_id "
                + "WHERE p.name = 'javascript-correctness' ORDER BY w.dimension", String.class))
                .containsExactly("COMPLEXITY=0", "CORRECTNESS=100", "PERFORMANCE=0", "STYLE=0");
    }
}

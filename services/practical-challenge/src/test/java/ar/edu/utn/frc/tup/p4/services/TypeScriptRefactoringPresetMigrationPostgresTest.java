package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A refactoring challenge without a rubric of its own reads the preset {@code <language>-refactoring}, so the real
 * migrations must leave one for TypeScript, next to the JavaScript one, with the weights that score refactoring.
 * Skipped when Docker is not available, like the other PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
@SuppressWarnings("PMD.CommentSize")
class TypeScriptRefactoringPresetMigrationPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TypeScriptRefactoringPresetMigrationPostgresTest.class);

    private static final String MIGRATION = "db/migration/V192__typescript_refactoring_rubric_preset.sql";

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateToTheLatest() {
        dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void theTypeScriptRefactoringPresetIsActiveAndScoresMaintainability() {
        List<Map<String, Object>> profiles = jdbc.queryForList(
                "select evaluation_profile_id, language, is_active, style_checks from evaluation_profiles"
                        + " where name = 'typescript-refactoring' and owner_challenge_id is null");

        assertThat(profiles).hasSize(1);
        assertThat(profiles.get(0)).containsEntry("language", "TYPESCRIPT").containsEntry("is_active", true)
                .containsEntry("style_checks", "NAMING,LONG_METHOD,DUPLICATE_LITERAL");
        Map<String, Integer> weights = new HashMap<>();
        jdbc.queryForList("select dimension, weight from profile_dimension_weights where evaluation_profile_id = ?",
                profiles.get(0).get("evaluation_profile_id"))
                .forEach(row -> weights.put((String) row.get("dimension"), ((Number) row.get("weight")).intValue()));
        assertThat(weights).containsEntry("CORRECTNESS", 40).containsEntry("PERFORMANCE", 0)
                .containsEntry("COMPLEXITY", 40).containsEntry("STYLE", 20);
    }

    @Test
    void runningTheMigrationAgainLeavesTheSamePresetAndWeights() throws SQLException {
        int profiles = count("select count(*) from evaluation_profiles where name = 'typescript-refactoring'");
        int weights = count("select count(*) from profile_dimension_weights w join evaluation_profiles p"
                + " on p.evaluation_profile_id = w.evaluation_profile_id where p.name = 'typescript-refactoring'");

        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(MIGRATION));
        }

        assertThat(profiles).isEqualTo(1);
        assertThat(weights).isEqualTo(4);
        assertThat(count("select count(*) from evaluation_profiles where name = 'typescript-refactoring'"))
                .isEqualTo(profiles);
        assertThat(count("select count(*) from profile_dimension_weights w join evaluation_profiles p"
                + " on p.evaluation_profile_id = w.evaluation_profile_id where p.name = 'typescript-refactoring'"))
                .isEqualTo(weights);
    }

    @Test
    void everyLanguageThatCanRefactorHasItsDefaultPreset() {
        // The names EvaluationRubricService reads for a refactoring challenge of each language it can create.
        assertThat(jdbc.queryForList("select name from evaluation_profiles where owner_challenge_id is null"
                + " and name in ('javascript-refactoring', 'typescript-refactoring')", String.class))
                .containsExactlyInAnyOrder("javascript-refactoring", "typescript-refactoring");
    }

    private static int count(String sql) {
        Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }
}

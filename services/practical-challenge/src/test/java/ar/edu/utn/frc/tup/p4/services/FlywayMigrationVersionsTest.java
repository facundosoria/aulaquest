package ar.edu.utn.frc.tup.p4.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Flyway only runs in the {@code prod} profile, so a duplicated migration version passes every other test and only
 * fails when the service boots after a deploy. This test reads the scripts the way Flyway does and needs no database.
 */
class FlywayMigrationVersionsTest {

    @Test
    void everyMigrationHasItsOwnVersion() throws IOException {
        Resource[] scripts =
                new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*__*.sql");

        Map<String, List<String>> scriptsByVersion = Arrays.stream(scripts)
                .map(Resource::getFilename)
                .collect(Collectors.groupingBy(name -> name.substring(1, name.indexOf("__"))));

        Map<String, List<String>> duplicated = scriptsByVersion.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        assertThat(scripts).isNotEmpty();
        assertThat(duplicated)
                .as("Flyway refuses to start when two migrations share a version")
                .isEmpty();
    }

    @Test
    void theUsageBudgetMigrationIsAdditiveWithoutDefaultsOrBackfill() throws IOException {
        Resource script = new PathMatchingResourcePatternResolver()
                .getResource("classpath:db/migration/V214__assistant_usage_budget.sql");
        String sql = new String(script.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                .lines().filter(line -> !line.startsWith("--")).collect(Collectors.joining("\n")).toUpperCase();

        assertThat(sql).contains("ASSISTANT_MAX_TURNS INTEGER CHECK (ASSISTANT_MAX_TURNS IS NULL OR "
                + "ASSISTANT_MAX_TURNS > 0)");
        assertThat(sql).doesNotContain("ASSISTANT_MAX_STEPS");
        assertThat(sql).contains("STARTS_TURN BOOLEAN;");
        assertThat(sql).contains("CREATE INDEX IDX_ASSISTANT_STEPS_ATTEMPT_TURN ON ASSISTANT_STEPS (ATTEMPT_ID, TURN_ID)");
        assertThat(sql).doesNotContain("DEFAULT").doesNotContain("UPDATE ").doesNotContain("NOT NULL")
                .doesNotContain("DROP ");
    }
}

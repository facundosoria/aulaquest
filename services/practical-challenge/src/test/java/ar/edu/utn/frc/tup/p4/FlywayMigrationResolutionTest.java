package ar.edu.utn.frc.tup.p4;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlywayMigrationResolutionTest {

    private static final Pattern MIGRATION_NAME = Pattern.compile("V([1-9][0-9]*)__[a-z][a-z0-9_]*\\.sql");

    @Test
    void sourceMigrationNamesHaveUniqueVersionsAndTheExpectedFormat() throws Exception {
        try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
            verifyNames(files.filter(Files::isRegularFile).map(file -> file.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void duplicateVersionNamesIdentifyBothConflictingFiles() {
        assertThatThrownBy(() -> verifyNames(List.of("V55__attempt_review_marks.sql",
                "V55__typescript_rubric_preset.sql")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("V55__attempt_review_marks.sql", "V55__typescript_rubric_preset.sql");
    }

    @Test
    void malformedVersionNamesAreNotSilentlyIgnored() {
        for (String name : List.of("V57_typescript.sql", "V057__typescript.sql", "Vx__typescript.sql",
                "V57__TypeScript.sql", "V57__typescript.txt")) {
            assertThatThrownBy(() -> verifyNames(List.of(name)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining(name);
        }
    }

    @Test
    void intentionallyUnusedVersionsDoNotRequirePlaceholderMigrations() {
        verifyNames(List.of("V50__first.sql", "V53__next.sql"));
    }

    private static void verifyNames(List<String> files) {
        Map<String, String> versions = new LinkedHashMap<>();
        for (String file : files) {
            var name = MIGRATION_NAME.matcher(file);
            if (!name.matches()) {
                throw new IllegalStateException("Invalid migration filename: " + file);
            }
            String previous = versions.putIfAbsent(name.group(1), file);
            if (previous != null) {
                throw new IllegalStateException("Duplicate Flyway version " + name.group(1) + ": "
                        + previous + " conflicts with " + file);
            }
        }
    }

    @Test
    void resolvesProductionMigrationsWithoutValidatingUnappliedMigrations() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:h2:mem:flyway-migration-resolution;DB_CLOSE_DELAY=-1", "sa", "")
                .locations("classpath:db/migration")
                .load();

        var migrations = flyway.info().all();

        assertThat(migrations)
                .extracting(migration -> migration.getVersion().getVersion())
                .contains("41", "42")
                .doesNotHaveDuplicates();
        assertThat(flyway.info().pending()).hasSize(migrations.length);
    }
}

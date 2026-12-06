package com.utn.socialnotifications.support;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Guards the Flyway migration folder against the two mistakes that silently break every environment:
 * two files sharing the same version (Flyway aborts on startup with
 * {@code Found more than one migration with version N}) and a file whose name Flyway does not
 * recognise, which it skips without complaining.
 *
 * <p>Reads the source folder instead of the classpath on purpose: stale copies under
 * {@code target/classes} from an earlier build would otherwise show up as duplicates.</p>
 */
class MigrationVersionsTest {

    private static final Pattern MIGRATION_NAME = Pattern.compile("^V(\\d+(?:[._]\\d+)*)__.+\\.sql$");

    private static final List<String> CANDIDATE_DIRS = List.of(
            "src/main/resources/db/migration",
            "notificaciones/src/main/resources/db/migration");

    @Test
    void noTwoMigrationsShareTheSameVersion() throws IOException {
        Map<String, List<String>> byVersion = new LinkedHashMap<>();
        for (String fileName : migrationFileNames()) {
            Matcher matcher = MIGRATION_NAME.matcher(fileName);
            if (matcher.matches()) {
                String version = matcher.group(1).replace('_', '.');
                byVersion.computeIfAbsent(version, key -> new ArrayList<>()).add(fileName);
            }
        }

        List<String> duplicates = byVersion.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> "V" + entry.getKey() + " -> " + entry.getValue())
                .toList();

        assertTrue(duplicates.isEmpty(),
                () -> "Two or more migrations share a version, so Flyway will refuse to start. "
                        + "Renumber one of them to the next free version and update its rollback script: "
                        + duplicates);
    }

    @Test
    void everyMigrationFollowsTheFlywayNamingConvention() throws IOException {
        List<String> invalid = migrationFileNames().stream()
                .filter(fileName -> !MIGRATION_NAME.matcher(fileName).matches())
                .toList();

        assertTrue(invalid.isEmpty(),
                () -> "These files live in db/migration but Flyway will ignore them; "
                        + "the expected shape is V<version>__<description>.sql: " + invalid);
    }

    private static List<String> migrationFileNames() throws IOException {
        Path directory = migrationDirectory();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .toList();
        }
    }

    private static Path migrationDirectory() {
        for (String candidate : CANDIDATE_DIRS) {
            Path path = Path.of(candidate);
            if (Files.isDirectory(path)) {
                return path;
            }
        }
        throw new IllegalStateException("Could not find the Flyway migration folder from " + Path.of("").toAbsolutePath());
    }
}

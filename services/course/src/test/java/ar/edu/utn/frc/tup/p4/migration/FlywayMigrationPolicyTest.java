package ar.edu.utn.frc.tup.p4.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the Flyway policy documented in docs/flyway-migraciones.md. */
class FlywayMigrationPolicyTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");
    private static final Pattern VERSIONED = Pattern.compile("V(\\d+)__[a-z0-9_]+\\.sql");

    @Test
    void everyMigrationIsWellNamedAndOwnsAUniqueVersion() throws IOException {
        List<String> names;
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            names = files.map(file -> file.getFileName().toString()).sorted().toList();
        }

        Set<Integer> versions = new HashSet<>();
        for (String name : names) {
            Matcher matcher = VERSIONED.matcher(name);
            assertTrue(matcher.matches(), "Invalid migration name: " + name);
            assertTrue(versions.add(Integer.parseInt(matcher.group(1))), "Duplicated version: " + name);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {".compose/docker-compose.yml", ".compose/docker-compose-integration.yml",
        ".tpi/platform/docker-compose.yml"})
    void composePinsThePolicyInsteadOfRelyingOnCliDefaults(String composeFile) throws IOException {
        String compose = Files.readString(Path.of(composeFile));

        assertTrue(compose.contains("FLYWAY_OUT_OF_ORDER: \"false\""), composeFile);
        assertTrue(compose.contains("FLYWAY_CLEAN_DISABLED: \"true\""), composeFile);
        assertTrue(compose.contains("FLYWAY_VALIDATE_MIGRATION_NAMING: \"true\""), composeFile);
    }

    @Test
    void platformDeployMigratesBeforeStartingTheApp() throws IOException {
        String compose = Files.readString(Path.of(".tpi/platform/docker-compose.yml"));

        assertTrue(compose.contains("flyway: {condition: service_completed_successfully}"),
                "app must wait for the migrations on the platform deploy");
        assertTrue(Files.readString(Path.of(".tpi/platform/up.sh")).contains("docker compose run --rm flyway"),
                "up.sh must migrate before recreating app, so a failed migration keeps the old app running");
    }
}

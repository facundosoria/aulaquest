package ar.edu.utn.frc.tup.p4.community.migrations;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Breaks the build when a merged Flyway migration is edited, renamed or removed.
 */
class FrozenMigrationsTest {

    private static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");
    private static final String MANIFEST_PATH = "src/test/resources/db/frozen-migrations.sha256";
    private static final Path MANIFEST = Path.of(MANIFEST_PATH);
    private static final String FIX_HINT = "Merged migrations are immutable: revert the edit and put the change "
            + "in a new migration with the next free version.";

    private static Map<String, String> frozen;
    private static Map<String, String> current;

    /**
     * Reads the manifest and hashes the migrations on disk once for every check.
     *
     * @throws IOException when a file cannot be read
     */
    @BeforeAll
    static void loadMigrations() throws IOException {
        frozen = readManifest();
        current = new TreeMap<>();
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            for (final Path file : files.filter(Files::isRegularFile).toList()) {
                current.put(file.getFileName().toString(), checksum(file));
            }
        }
    }

    @Test
    void frozenMigrationsAreStillPresent() {
        final List<String> missing = frozen.keySet().stream()
                .filter(name -> !current.containsKey(name))
                .toList();

        assertThat(missing)
                .as("Frozen migrations renamed or deleted. " + FIX_HINT)
                .isEmpty();
    }

    @Test
    void frozenMigrationsAreUnchanged() {
        final List<String> changed = frozen.entrySet().stream()
                .filter(entry -> current.containsKey(entry.getKey()))
                .filter(entry -> !entry.getValue().equals(current.get(entry.getKey())))
                .map(Map.Entry::getKey)
                .toList();

        assertThat(changed)
                .as("Frozen migrations edited. " + FIX_HINT)
                .isEmpty();
    }

    @Test
    void everyMigrationIsFrozen() {
        final List<String> unfrozen = current.entrySet().stream()
                .filter(entry -> !frozen.containsKey(entry.getKey()))
                .map(entry -> entry.getValue() + "  " + entry.getKey())
                .toList();

        assertThat(unfrozen)
                .as("New migrations must be frozen in the same PR: append these lines to " + MANIFEST_PATH)
                .isEmpty();
    }

    private static Map<String, String> readManifest() throws IOException {
        final Map<String, String> entries = new TreeMap<>();
        final List<String> duplicates = new ArrayList<>();
        for (final String line : Files.readAllLines(MANIFEST, StandardCharsets.UTF_8)) {
            final String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            final String[] parts = trimmed.split("\\s+", 2);
            if (entries.put(parts[1], parts[0]) != null) {
                duplicates.add(parts[1]);
            }
        }
        assertThat(duplicates).as("Migrations listed twice in " + MANIFEST_PATH).isEmpty();
        return entries;
    }

    // Line endings and a BOM are dropped first, so a CRLF checkout on Windows and an LF
    // checkout in CI hash the same; Flyway's own checksum ignores them too.
    private static String checksum(final Path file) throws IOException {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        if (!content.isEmpty() && content.charAt(0) == '﻿') {
            content = content.substring(1);
        }
        content = content.replace("\r\n", "\n");
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}

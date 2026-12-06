package com.utn.socialnotifications.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The organization-scope migrations were repeatedly renumbered as {@code develop} claimed earlier
 * versions. They now sit after develop's V104 Discord change, V108-V116 campaign chain, and V117
 * notification category migration. This test pins that order, so a later merge cannot slip a
 * develop migration past them. Reads the source folder, like {@link MigrationVersionsTest}.
 */
class OrganizationScopeMigrationOrderTest {

    private static final List<String> MIGRATION_DIRS = List.of(
            "src/main/resources/db/migration",
            "notificaciones/src/main/resources/db/migration");

    private static final List<String> ROLLBACK_DIRS = List.of(
            "src/main/resources/db/rollback",
            "notificaciones/src/main/resources/db/rollback");

    /** Highest version owned by {@code develop} when the organization-scope migrations were renumbered. */
    private static final int LAST_DEVELOP_VERSION = 117;

    /** Highest version reserved for the organization-scope migrations. */
    private static final int LAST_ORGANIZATION_SCOPE_VERSION = 121;

    /** Id of the organization only Users seeds; no migration of this service may name it. */
    private static final String SEEDED_ORGANIZATION = "00000000-0000-4000-8000-" + "000000000001";

    private static final List<String> ORGANIZATION_SCOPE = List.of(
            "V118__notifications_organization_scope.sql",
            "V119__chat_and_governance_organization_scope.sql",
            "V120__suspended_organization.sql",
            "V121__scope_course_owned_notifications_data.sql");

    @Test
    void theOrganizationScopeMigrationsCloseTheHistoryAfterDevelopsLastOne() throws IOException {
        final List<String> after = migrationFileNames().stream()
                .filter(name -> versionOf(name) > LAST_DEVELOP_VERSION
                        && versionOf(name) <= LAST_ORGANIZATION_SCOPE_VERSION)
                .sorted(Comparator.comparingInt(OrganizationScopeMigrationOrderTest::versionOf))
                .toList();

        assertThat(after).containsExactlyElementsOf(ORGANIZATION_SCOPE);
    }

    @Test
    void theRetiredAlertRuleTableIsNotTouchedAfterItIsDropped() throws IOException {
        final String scoping = Files.readString(migrationDir().resolve(ORGANIZATION_SCOPE.get(3)));

        // V88 drops course_alert_rule. The only mention left is the comment that explains why.
        final String statements = scoping.lines()
                .filter(line -> !line.startsWith("--"))
                .reduce("", (left, right) -> left + right + "\n");
        assertThat(statements).doesNotContain("course_alert_rule");
    }

    @Test
    void theOrganizationScopeMigrationsDefaultNothingAndBackfillNothing() throws IOException {
        for (final String migration : ORGANIZATION_SCOPE) {
            final String statements = Files.readString(migrationDir().resolve(migration)).lines()
                    .filter(line -> !line.trim().startsWith("--"))
                    .reduce("", (left, right) -> left + right + "\n")
                    .toUpperCase(java.util.Locale.ROOT);

            assertThat(statements).as("%s names no organization", migration)
                    .doesNotContain(SEEDED_ORGANIZATION.toUpperCase(java.util.Locale.ROOT));
            assertThat(statements).as("%s adds no default", migration).doesNotContain(" DEFAULT ");
            assertThat(statements).as("%s drops no default", migration).doesNotContain("DROP DEFAULT");
            assertThat(statements).as("%s backfills nothing", migration).doesNotContain("\nUPDATE ");
        }
    }

    @Test
    void theEmptyDatabaseGuardCoversEveryTableTheScopeMakesRequired() throws IOException {
        final Pattern required = Pattern.compile(
                "ALTER TABLE (\\w+)\\s+ADD COLUMN organization_id UUID NOT NULL");
        final List<String> requiredTables = new ArrayList<>();
        for (final String migration : ORGANIZATION_SCOPE) {
            final Matcher matcher = required.matcher(Files.readString(migrationDir().resolve(migration)));
            while (matcher.find()) {
                requiredTables.add(matcher.group(1));
            }
        }
        final String guard = Files.readString(migrationDir().resolve(ORGANIZATION_SCOPE.get(0)));
        final String guardedList = guard.substring(guard.indexOf("ARRAY["), guard.indexOf("]"));

        assertThat(requiredTables).isNotEmpty();
        for (final String table : requiredTables) {
            assertThat(guardedList).as("V118 guard checks %s", table).contains("'" + table + "'");
        }
    }

    @Test
    void everyOrganizationScopeMigrationHasExactlyOneRollbackWithItsVersion() throws IOException {
        final List<String> rollbacks = fileNames(dir(ROLLBACK_DIRS), "^U\\d+__.+\\.sql$");

        for (final String migration : ORGANIZATION_SCOPE) {
            final int version = versionOf(migration);
            assertThat(rollbacks).as("rollback of %s", migration)
                    .filteredOn(name -> versionOf(name) == version)
                    .hasSize(1);
        }
    }

    @Test
    void theScopeRollbackDoesNotTouchTheRetiredAlertRuleTable() throws IOException {
        final int version = versionOf(ORGANIZATION_SCOPE.get(3));
        final String rollback = fileNames(dir(ROLLBACK_DIRS), "^U\\d+__.+\\.sql$").stream()
                .filter(name -> versionOf(name) == version)
                .findFirst()
                .orElseThrow();

        final String statements = Files.readString(dir(ROLLBACK_DIRS).resolve(rollback)).lines()
                .filter(line -> !line.startsWith("--"))
                .reduce("", (left, right) -> left + right + "\n");
        assertThat(statements).doesNotContain("course_alert_rule");
    }

    private static int versionOf(final String fileName) {
        return Integer.parseInt(fileName.substring(1, fileName.indexOf("__")));
    }

    private static List<String> migrationFileNames() throws IOException {
        return fileNames(migrationDir(), "^V\\d+__.+\\.sql$");
    }

    private static List<String> fileNames(final Path folder, final String pattern) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(path -> path.getFileName().toString())
                    .filter(name -> name.matches(pattern))
                    .toList();
        }
    }

    private static Path migrationDir() {
        return dir(MIGRATION_DIRS);
    }

    private static Path dir(final List<String> candidates) {
        return candidates.stream()
                .map(Path::of)
                .filter(Files::isDirectory)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("folder not found from the test working directory"));
    }
}

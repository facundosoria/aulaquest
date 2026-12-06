package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Upgrades a database built with the released develop migrations (through V138) to this branch's
 * head. The released base versions are asserted exactly, so a migration added below an applied
 * version fails here even though a fresh-database migration accepts it.
 */
class ReleasedBaseUpgradeMigrationTest {
    /** Last migration version present in the released develop branch. */
    private static final String RELEASED_BASE_VERSION = "138";

    /** Versions of the released develop migrations; the gaps between them stay unused. */
    private static final String RELEASED_BASE_VERSIONS = "1-45,49-58,62-65,69-83,86-98,100-116,135-138";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000f1");
    private static final UUID AUTHOR = UUID.fromString("00000000-0000-4000-8000-0000000000f2");
    private static final UUID CHALLENGE = UUID.fromString("11111111-0000-4000-8000-0000000000f1");
    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(ReleasedBaseUpgradeMigrationTest.class);
    private static JdbcTemplate jdbc;
    private static List<Integer> releasedBaseApplied;
    private static List<Integer> resolvedVersions;
    private static List<Integer> pendingVersions;
    private static MigrateResult upgrade;

    @BeforeAll
    static void migrateReleasedBaseThenHead() {
        Flyway base = flyway(RELEASED_BASE_VERSION);
        assertThat(base.migrate().success).isTrue();
        releasedBaseApplied = List.of(base.info().applied()).stream()
                .map(ReleasedBaseUpgradeMigrationTest::versionOf)
                .toList();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword()));
        jdbc.update("INSERT INTO challenge (id, organization_id, author_id, type, status, current_version,"
                + " created_by, created_at) VALUES (?, ?, ?, 'THEORETICAL', 'PUBLISHED', 1, ?, ?)",
                CHALLENGE, ORGANIZATION, AUTHOR, AUTHOR,
                Timestamp.valueOf(LocalDateTime.of(2026, 3, 1, 10, 0)));

        List<MigrationInfo> resolved = List.of(flyway(null).info().all());
        resolvedVersions = resolved.stream().map(ReleasedBaseUpgradeMigrationTest::versionOf).toList();
        pendingVersions = resolved.stream()
                .filter(migration -> migration.getState() == MigrationState.PENDING)
                .map(ReleasedBaseUpgradeMigrationTest::versionOf)
                .toList();
        upgrade = flyway(null).migrate();
    }

    @Test
    void keepsEveryMigrationAtOrAboveTheReleasedBase() {
        int releasedBase = Integer.parseInt(RELEASED_BASE_VERSION);
        Set<Integer> baseVersions = expand(RELEASED_BASE_VERSIONS);
        assertThat(releasedBaseApplied)
                .as("the released base must apply exactly its own migrations, not a lower-numbered new one")
                .hasSize(baseVersions.size())
                .allMatch(baseVersions::contains);
        assertThat(resolvedVersions)
                .as("a migration numbered at or below V%s would be rejected on upgrade", RELEASED_BASE_VERSION)
                .allMatch(version -> baseVersions.contains(version) || version > releasedBase);
        assertThat(pendingVersions)
                .as("only migrations above the released base may still be pending")
                .allMatch(version -> version > releasedBase);
    }

    @Test
    void appliesOnlyThePendingMigrationsOnTopOfTheReleasedBase() {
        assertThat(upgrade.success).isTrue();
        assertThat(upgrade.migrationsExecuted).isEqualTo(pendingVersions.size());
        assertThat(flyway(null).info().pending()).isEmpty();
        assertThat(flyway(null).info().current().getVersion().getVersion()).isEqualTo(
                String.valueOf(resolvedVersions.stream().mapToInt(Integer::intValue).max().orElseThrow()));
        assertThat(jdbc.queryForObject("SELECT status FROM challenge WHERE id = ?", String.class, CHALLENGE))
                .as("rows persisted before the upgrade survive it")
                .isEqualTo("PUBLISHED");
    }

    private static Flyway flyway(String target) {
        var configuration = Flyway.configure()
                .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                .locations("classpath:db/migration");
        if (target != null) {
            configuration.target(MigrationVersion.fromVersion(target));
        }
        return configuration.load();
    }

    private static int versionOf(MigrationInfo migration) {
        return Integer.parseInt(migration.getVersion().getVersion());
    }

    private static Set<Integer> expand(String ranges) {
        Set<Integer> versions = new LinkedHashSet<>();
        for (String range : ranges.split(",")) {
            String[] bounds = range.split("-");
            int first = Integer.parseInt(bounds[0]);
            int last = bounds.length == 1 ? first : Integer.parseInt(bounds[1]);
            for (int version = first; version <= last; version++) {
                versions.add(version);
            }
        }
        return versions;
    }
}

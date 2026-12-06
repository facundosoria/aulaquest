package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Publication revision migrations (V87 to V91) applied over a populated database. The organization
 * scope introduced by V78 and restored by V82 needs an empty database, so the populated fixture cannot
 * come from {@link PopulatedUpgradeMigrationTest} (frozen at V77). It is seeded at V86, the last version
 * before the journal exists, and migrated to the head.
 */
@Testcontainers
@SuppressWarnings("PMD.CommentSize")
class PublicationRevisionUpgradeMigrationTest {

    private static final String LAST_VERSION_BEFORE_THE_JOURNAL = "86";
    private static final UUID AUTHOR = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID STUDENT = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
    private static final UUID PUBLISHED_PRACTICAL = UUID.fromString("11111111-0000-0000-0000-000000000001");
    private static final UUID PUBLISHED_PRACTICAL_VERSION = UUID.fromString("22222222-0000-0000-0000-000000000001");
    private static final UUID SECOND_PUBLISHED_PRACTICAL = UUID.fromString("11111111-0000-0000-0000-000000000002");
    private static final UUID PUBLISHED_THEORETICAL = UUID.fromString("11111111-0000-0000-0000-000000000003");
    private static final UUID DRAFT_PRACTICAL = UUID.fromString("11111111-0000-0000-0000-000000000004");
    private static final UUID ATTEMPT = UUID.fromString("33333333-0000-0000-0000-000000000001");
    private static final LocalDateTime OPENED_AT = LocalDateTime.of(2026, 3, 1, 10, 0);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migratePopulatedDatabase() {
        migrate(LAST_VERSION_BEFORE_THE_JOURNAL);
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        insertChallenge(PUBLISHED_PRACTICAL, "PRACTICAL", "PUBLISHED");
        insertChallenge(SECOND_PUBLISHED_PRACTICAL, "PRACTICAL", "PUBLISHED");
        insertChallenge(PUBLISHED_THEORETICAL, "THEORETICAL", "PUBLISHED");
        insertChallenge(DRAFT_PRACTICAL, "PRACTICAL", "DRAFT");
        insertVersion();
        insertAttempt();
        migrate(null);
    }

    @Test
    void marksOnlyThePublishedPracticalChallengesAsLegacy() {
        assertThat(jdbc.queryForList("SELECT challenge_id FROM challenge_publication_revision "
                + "WHERE status = 'LEGACY' ORDER BY challenge_id", UUID.class))
                .as("V87 marks only the already published practical challenges as LEGACY")
                .containsExactly(PUBLISHED_PRACTICAL, SECOND_PUBLISHED_PRACTICAL);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_publication_revision", Integer.class))
                .as("a draft or theoretical challenge gets no journal row").isEqualTo(2);
    }

    @Test
    void neverFabricatesADigestOrAPublicationIdentity() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_publication_revision "
                + "WHERE draft_revision IS NOT NULL OR publication_id IS NOT NULL "
                + "OR practical_revision IS NOT NULL OR confirmed_at IS NOT NULL", Integer.class))
                .as("V87 never fabricates a digest, publication identity or revision").isZero();
    }

    @Test
    void pinsEveryLegacyRowAsThePublicationItsChallengeWasPublishedWith() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_publication_revision "
                + "WHERE status = 'LEGACY' AND published_at IS NULL", Integer.class))
                .as("V90 pins every LEGACY row").isZero();
    }

    @Test
    void leavesAttemptsOpenedBeforeThePublicationIdentityUnstamped() {
        assertThat(columnExists("publication_freeze_id")).isTrue();
        assertThat(columnExists("publication_id")).isTrue();
        assertThat(columnExists("publication_revision")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE id = ? AND publication_freeze_id IS NULL "
                + "AND publication_id IS NULL AND publication_revision IS NULL", Integer.class, ATTEMPT))
                .as("V89 never stamps or backfills attempts opened before the publication identity existed")
                .isEqualTo(1);
    }

    @Test
    void indexesTheForeignKeyOfTheAttemptPublicationFreeze() {
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE tablename = 'attempt' "
                + "AND indexname = 'idx_attempt_publication_freeze'", String.class))
                .as("V91 indexes the V89 foreign key").hasSize(1);
    }

    private static void migrate(String target) {
        var configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration");
        if (target != null) {
            configuration.target(MigrationVersion.fromVersion(target));
        }
        configuration.load().migrate();
    }

    private static void insertChallenge(UUID id, String type, String status) {
        jdbc.update("INSERT INTO challenge (id, organization_id, author_id, type, status, current_version,"
                + " created_by, created_at) VALUES (?, ?, ?, ?, ?, 1, ?, ?)",
                id, TestOrganizations.TEST_ORGANIZATION, AUTHOR, type, status, AUTHOR,
                Timestamp.valueOf(OPENED_AT.minusDays(1)));
    }

    private static void insertVersion() {
        jdbc.update("INSERT INTO challenge_version (id, challenge_id, version_number, title, difficulty,"
                + " content_reference, created_by, created_at, retries, approval_threshold, mandatory)"
                + " VALUES (?, ?, 1, 'Historical version', 'MEDIUM', 'content-ref', ?, ?, 2, 60, TRUE)",
                PUBLISHED_PRACTICAL_VERSION, PUBLISHED_PRACTICAL, AUTHOR, Timestamp.valueOf(OPENED_AT.minusDays(1)));
    }

    private static void insertAttempt() {
        jdbc.update("INSERT INTO attempt (id, organization_id, student_id, challenge_id, challenge_version_id,"
                + " course_id, attempt_number, status, started_at, created_by, created_at, category,"
                + " correction_idempotency_key) VALUES (?, ?, ?, ?, ?, ?, 1, 'STARTED', ?, ?, ?, 'NORMAL', ?)",
                ATTEMPT, TestOrganizations.TEST_ORGANIZATION, STUDENT, PUBLISHED_PRACTICAL,
                PUBLISHED_PRACTICAL_VERSION, COURSE, Timestamp.valueOf(OPENED_AT), STUDENT,
                Timestamp.valueOf(OPENED_AT), UUID.randomUUID());
    }

    private static boolean columnExists(String column) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = 'attempt' AND column_name = ?",
                Integer.class, column);
        return count != null && count > 0;
    }
}

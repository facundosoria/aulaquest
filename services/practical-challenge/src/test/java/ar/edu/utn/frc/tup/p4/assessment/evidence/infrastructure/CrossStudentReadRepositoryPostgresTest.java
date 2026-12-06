package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V138 and the cross-student queries on real PostgreSQL: they reach only attempts of the same organization,
 * challenge and course cohort, ignore erased and small pastes and text copied in the editor, and use the
 * indexes the migration adds.
 */
@Testcontainers(disabledWithoutDocker = true)
class CrossStudentReadRepositoryPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(CrossStudentReadRepositoryPostgresTest.class);
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String COHORT = "cohort-1";
    private static final String HASH = "sha256:shared";
    private static final String HASH64 = "0".repeat(64);
    private static final int MIN = 200;

    private static JdbcTemplate jdbc;
    private static CrossStudentReadRepository repository;
    private static long sequence;

    private String challenge;

    @BeforeEach
    void seed() {
        if (jdbc == null) {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            jdbc = new JdbcTemplate(source);
            repository = new CrossStudentReadRepository(jdbc);
        }
        challenge = seedChallenge(ORGANIZATION);
    }

    @Test
    void theMigrationAddsTheIndexesTheQueriesNeed() {
        List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()",
                String.class);

        assertThat(indexes).contains("idx_assessment_events_paste_hash", "idx_session_device_key",
                "idx_attempts_challenge_cohort");
    }

    @Test
    void theSharedPasteQueryUsesTheExpressionIndexAndItsPlanCanBeRead() {
        UUID first = attempt(challenge, ORGANIZATION, COHORT, "student-1");
        UUID second = attempt(challenge, ORGANIZATION, COHORT, "student-2");
        paste(session(first, "key-1"), HASH, 500, false);
        paste(session(second, "key-2"), HASH, 500, false);
        jdbc.execute("ANALYZE assessment_events");

        String plan = jdbc.queryForList("EXPLAIN " + CrossStudentReadRepository.SHARED_PASTES
                .replaceFirst("[?]", "'x'").replace("?", "200"),
                String.class).stream().collect(Collectors.joining("\n"));
        String lookup = jdbc.execute((java.sql.Connection connection) -> {
            try (var statement = connection.createStatement()) {
                statement.execute("SET enable_seqscan = off");
                var rows = statement.executeQuery("EXPLAIN SELECT 1 FROM assessment_events WHERE event_type = "
                        + "'EDITOR_PASTE' AND (payload ->> 'textHash') = 'sha256:shared'");
                StringBuilder text = new StringBuilder();
                while (rows.next()) {
                    text.append(rows.getString(1)).append('\n');
                }
                statement.execute("RESET enable_seqscan");
                return text.toString();
            }
        });

        assertThat(plan).contains("assessment_events");
        assertThat(lookup).contains("idx_assessment_events_paste_hash");
    }

    @Test
    void findsTheSameOutsidePasteOfAnotherStudentOfTheSameCourse() {
        UUID mine = attempt(challenge, ORGANIZATION, COHORT, "student-1");
        UUID other = attempt(challenge, ORGANIZATION, COHORT, "student-2");
        UUID ownPaste = paste(session(mine, "key-1"), HASH, 500, false);
        paste(session(other, "key-2"), HASH, 800, false);

        List<CrossStudentReadRepository.SharedPaste> found = repository.findSharedPastes(mine.toString(), MIN);

        assertThat(found).singleElement().satisfies(paste -> {
            assertThat(paste.eventId()).isEqualTo(ownPaste);
            assertThat(paste.otherAttemptId()).isEqualTo(other.toString());
            assertThat(paste.textHash()).isEqualTo(HASH);
            assertThat(paste.chars()).isEqualTo(500);
        });
        assertThat(repository.findSharedPastes(other.toString(), MIN)).singleElement()
                .satisfies(paste -> assertThat(paste.otherAttemptId()).isEqualTo(mine.toString()));
    }

    @Test
    void neverReachesAnotherOrganizationAnotherChallengeOrAnotherCourse() {
        UUID mine = attempt(challenge, ORGANIZATION, COHORT, "student-1");
        paste(session(mine, "key-1"), HASH, 500, false);
        String otherChallenge = seedChallenge(ORGANIZATION);
        String foreignChallenge = seedChallenge(OTHER_ORGANIZATION);
        paste(session(attempt(otherChallenge, ORGANIZATION, COHORT, "student-2"), "key-2"), HASH, 500, false);
        paste(session(attempt(challenge, ORGANIZATION, "cohort-2", "student-3"), "key-3"), HASH, 500, false);
        paste(session(attempt(foreignChallenge, OTHER_ORGANIZATION, COHORT, "student-4"), "key-4"), HASH, 500, false);
        UUID sameChallengeOtherOrganization = attempt(challenge, OTHER_ORGANIZATION, COHORT, "student-5");
        paste(session(sameChallengeOtherOrganization, "key-5"), HASH, 500, false);

        assertThat(repository.findSharedPastes(mine.toString(), MIN)).isEmpty();
        assertThat(repository.findSharedPastes(sameChallengeOtherOrganization.toString(), MIN)).isEmpty();
    }

    @Test
    void ignoresSmallPastesErasedPayloadsAndTextCopiedInTheEditor() {
        UUID mine = attempt(challenge, ORGANIZATION, COHORT, "student-1");
        UUID other = attempt(challenge, ORGANIZATION, COHORT, "student-2");
        UUID mySession = session(mine, "key-1");
        UUID otherSession = session(other, "key-2");
        paste(mySession, "small", 199, false);
        paste(otherSession, "small", 900, false);
        paste(mySession, "erased", 500, true);
        paste(otherSession, "erased", 500, true);
        paste(mySession, "copied", 500, false);
        copy(mySession, "copied");
        paste(otherSession, "copied", 500, false);
        paste(mySession, "copiedByTheOther", 500, false);
        paste(otherSession, "copiedByTheOther", 500, false);
        copy(otherSession, "copiedByTheOther");

        assertThat(repository.findSharedPastes(mine.toString(), MIN)).isEmpty();
    }

    @Test
    void findsOtherStudentsOfTheCourseThatUsedTheSameDeviceKey() {
        UUID mine = attempt(challenge, ORGANIZATION, COHORT, "student-1");
        UUID sharing = attempt(challenge, ORGANIZATION, COHORT, "student-2");
        session(mine, "device-1");
        session(sharing, "device-1");
        UUID sameStudentAgain = attempt(challenge, ORGANIZATION, COHORT, "student-1");
        session(sameStudentAgain, "device-1");
        session(attempt(challenge, ORGANIZATION, "cohort-2", "student-3"), "device-1");
        session(attempt(challenge, OTHER_ORGANIZATION, COHORT, "student-4"), "device-1");
        session(attempt(seedChallenge(ORGANIZATION), ORGANIZATION, COHORT, "student-5"), "device-1");
        session(attempt(challenge, ORGANIZATION, COHORT, "student-6"), "another-device");

        assertThat(repository.findSharedDeviceAttempts(mine.toString())).containsExactly(sharing.toString());
        assertThat(repository.findSharedDeviceAttempts(UUID.randomUUID().toString())).isEmpty();
    }

    private String seedChallenge(UUID organization) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,tests_version_commit_sha,creation_datetime,version,"
                + "organization_id) VALUES (?, ?, 'test', 'https://example.invalid', 'sha', ?, now(), 1, ?)", id,
                type, "b".repeat(40), organization);
        return id;
    }

    private UUID attempt(String challengeId, UUID organization, String cohort, String student) {
        UUID attempt = UUID.randomUUID();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                + " grading_mode, organization_id, course_cohort_id, student_id) VALUES (?, ?,"
                + " 'https://example.invalid/attempt', now(), 'AUTOMATIC', ?, ?, ?)", attempt.toString(), challengeId,
                organization, cohort, student);
        return attempt;
    }

    private UUID session(UUID attempt, String deviceKey) {
        UUID session = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (session_id, attempt_id, student_id, device_key_id,
                    device_public_key, install_id, app_version, os, token_expires_at,
                    scopes, state, liveness, created_at, version)
                VALUES (?, ?, 'student', ?, 'public-key', ?, '1.0', 'test', now() + interval '1 day',
                    'INGEST', 'ACTIVE', 'ONLINE', now(), 0)
                """, session, attempt.toString(), deviceKey, UUID.randomUUID());
        return session;
    }

    private UUID paste(UUID session, String hash, int bytes, boolean erased) {
        String payload = erased ? "{\"erased\":true,\"erasureEventId\":\"" + UUID.randomUUID() + "\"}"
                : "{\"file\":\"A.java\",\"originalBytes\":" + bytes + ",\"textHash\":\"" + hash + "\"}";
        return insert(session, "EDITOR_PASTE", payload);
    }

    private void copy(UUID session, String hash) {
        insert(session, "EDITOR_COPY", "{\"textHash\":\"" + hash + "\"}");
    }

    private UUID insert(UUID session, String type, String payload) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'CLIENT', ?, ?, ?, ?, 1, CAST(? AS jsonb), ?, ?, ?, ?, 'AGENT', 'CLIENT_REPORTED')
                """, id, session, ++sequence, Timestamp.from(Instant.parse("2026-10-30T12:00:00Z")),
                Timestamp.from(Instant.parse("2026-10-30T12:00:00Z")), type, payload, payload, HASH64, HASH64, HASH64);
        return id;
    }
}

package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The reads of the integrity panel on real PostgreSQL: pairs and the board only reach attempts of the same
 * organization and course cohort, and the audit table accepts the new read actions (V139).
 */
@Testcontainers(disabledWithoutDocker = true)
class IntegrityReadsPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(IntegrityReadsPostgresTest.class);
    private static final UUID ORG = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER_ORG = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String VERSION = "winnow-v1";

    private static JdbcTemplate jdbc;
    private static SimilarityQueryRepository queries;
    private static IntegrityBoardRepository board;

    private String challenge;

    @BeforeEach
    void seed() {
        if (jdbc == null) {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            jdbc = new JdbcTemplate(source);
            queries = new SimilarityQueryRepository(jdbc);
            board = new IntegrityBoardRepository(jdbc);
        }
        challenge = seedChallenge();
    }

    @Test
    void pairsOnlyIncludeAttemptsOfTheSameOrganizationAndCohort() {
        String mine = attempt(ORG, "cohort-1", "s1");
        String sameCohort = attempt(ORG, "cohort-1", "s2");
        String otherCohort = attempt(ORG, "cohort-2", "s3");
        String otherOrg = attempt(OTHER_ORG, "cohort-1", "s4");
        pair(mine, sameCohort, 0.9, ORG);
        pair(mine, otherCohort, 0.8, ORG);
        pair(mine, otherOrg, 0.7, OTHER_ORG);

        List<SimilarityQueryRepository.StoredPair> pairs = queries.findPairs(mine, VERSION);

        assertThat(pairs).singleElement().satisfies(found -> {
            assertThat(found.otherAttemptId()).isEqualTo(sameCohort);
            assertThat(found.otherStudentId()).isEqualTo("s2");
            assertThat(found.score()).isEqualTo(0.9);
            assertThat(found.requestedIsFirst()).isEqualTo(mine.compareTo(sameCohort) < 0);
        });
        assertThat(queries.findPairs(otherCohort, VERSION)).isEmpty();
        assertThat(queries.findOrganization(mine)).contains(ORG);
        assertThat(queries.findOrganization(UUID.randomUUID().toString())).isEmpty();
        assertThat(queries.findJobStatus(mine, ORG)).isEmpty();
    }

    @Test
    void pairsCarryTheOrdinalAndSubmissionOfTheOtherAttempt() {
        String mine = attempt(ORG, "cohort-1", "s1");
        String other = attempt(ORG, "cohort-1", "s2");
        jdbc.update("UPDATE attempts SET attempt_ordinal = 2, submission_datetime = '2026-10-30T10:00:00Z' "
                + "WHERE attempt_id = ?", other);
        pair(mine, other, 0.9, ORG);

        assertThat(queries.findPairs(mine, VERSION)).singleElement().satisfies(found -> {
            assertThat(found.otherAttemptOrdinal()).isEqualTo(2);
            assertThat(found.otherSubmittedAt()).isEqualTo(java.time.Instant.parse("2026-10-30T10:00:00Z"));
        });
    }

    @Test
    void integrityRowsCarryOrdinalCorrectionAndMostSimilar() {
        String mine = attempt(ORG, "cohort-1", "s1");
        String weaker = attempt(ORG, "cohort-1", "s2");
        String closest = attempt(ORG, "cohort-1", "s3");
        jdbc.update("UPDATE attempts SET attempt_ordinal = 2 WHERE attempt_id = ?", mine);
        pair(mine, weaker, 0.4, ORG);
        pair(mine, closest, 0.9, ORG);
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (java.sql.Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
                statement.execute("INSERT INTO engine_corrections (engine_correction_id, attempt_id,"
                        + " evaluation_profile_id, status, quality, creation_datetime) VALUES ('"
                        + UUID.randomUUID() + "', '" + mine + "', '" + UUID.randomUUID() + "', 'ERROR', NULL, now())");
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });

        IntegrityBoardRepository.BoardAttempt row = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 10)
                .stream().filter(found -> found.attemptId().equals(mine)).findFirst().orElseThrow();

        assertThat(row.attemptOrdinal()).isEqualTo(2);
        assertThat(row.correctionStatus()).isEqualTo("ERROR");
        assertThat(row.maxSimilarity()).isEqualTo(0.9);
        assertThat(row.mostSimilarAttemptId()).isEqualTo(closest);
        assertThat(row.mostSimilarStudentId()).isEqualTo("s3");
    }

    @Test
    void anotherOrganizationsAttemptIsNeverTheMostSimilar() {
        String mine = attempt(ORG, "cohort-1", "s1");
        String sameOrg = attempt(ORG, "cohort-1", "s2");
        String otherOrg = attempt(OTHER_ORG, "cohort-1", "s3");
        pair(mine, sameOrg, 0.3, ORG);
        pair(mine, otherOrg, 0.99, OTHER_ORG);

        IntegrityBoardRepository.BoardAttempt row = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 10)
                .stream().filter(found -> found.attemptId().equals(mine)).findFirst().orElseThrow();

        assertThat(row.mostSimilarAttemptId()).isEqualTo(sameOrg);
        assertThat(row.maxSimilarity()).isEqualTo(0.3);
    }

    @Test
    void theBoardListsTheCohortAttemptsOfTheChallengeWithTheirHighestSimilarity() {
        String first = attempt(ORG, "cohort-1", "s1");
        String second = attempt(ORG, "cohort-1", "s2");
        String third = attempt(ORG, "cohort-1", "s3");
        attempt(ORG, "cohort-2", "s4");
        attempt(OTHER_ORG, "cohort-1", "s5");
        pair(first, second, 0.4, ORG);
        pair(first, third, 0.9, ORG);
        pair(first, attempt(ORG, "cohort-2", "s6"), 0.99, ORG);

        List<IntegrityBoardRepository.BoardAttempt> rows = board.findAttempts("cohort-1", challenge, ORG, "", VERSION,
                10);

        assertThat(rows).extracting(IntegrityBoardRepository.BoardAttempt::attemptId)
                .containsExactlyInAnyOrder(first, second, third);
        assertThat(rows).isSortedAccordingTo((left, right) -> left.attemptId().compareTo(right.attemptId()));
        assertThat(rows.stream().filter(row -> row.attemptId().equals(first)).findFirst().orElseThrow()
                .maxSimilarity()).isEqualTo(0.9);
        assertThat(rows.stream().filter(row -> row.attemptId().equals(second)).findFirst().orElseThrow()
                .maxSimilarity()).isEqualTo(0.4);
    }

    @Test
    void aPairWithAnotherAttemptOfTheSameStudentIsNeitherListedNorCountedOnTheBoard() {
        String mine = attempt(ORG, "cohort-1", "s1");
        String myRetry = attempt(ORG, "cohort-1", "s1");
        String classmate = attempt(ORG, "cohort-1", "s2");
        pair(mine, myRetry, 0.99, ORG);
        pair(mine, classmate, 0.5, ORG);

        assertThat(queries.findPairs(mine, VERSION)).extracting(SimilarityQueryRepository.StoredPair::otherAttemptId)
                .containsExactly(classmate);
        assertThat(queries.findPairs(myRetry, VERSION)).isEmpty();
        List<IntegrityBoardRepository.BoardAttempt> rows = board.findAttempts("cohort-1", challenge, ORG, "", VERSION,
                10);
        assertThat(rows.stream().filter(row -> row.attemptId().equals(mine)).findFirst().orElseThrow()
                .maxSimilarity()).isEqualTo(0.5);
        assertThat(rows.stream().filter(row -> row.attemptId().equals(myRetry)).findFirst().orElseThrow()
                .maxSimilarity()).isNull();
    }

    @Test
    void theBoardPagesByCursorAndHonoursTheOrganizationOnlyWhenEnforced() {
        String one = attempt(ORG, "cohort-1", "s1");
        String two = attempt(ORG, "cohort-1", "s2");
        attempt(OTHER_ORG, "cohort-1", "s3");
        List<String> ordered = List.of(one, two).stream().sorted().toList();

        List<IntegrityBoardRepository.BoardAttempt> firstPage = board.findAttempts("cohort-1", challenge, ORG, "",
                VERSION, 1);
        List<IntegrityBoardRepository.BoardAttempt> secondPage = board.findAttempts("cohort-1", challenge, ORG,
                ordered.get(0), VERSION, 5);
        List<IntegrityBoardRepository.BoardAttempt> unfiltered = board.findAttempts("cohort-1", challenge, null, "",
                VERSION, 10);

        assertThat(firstPage).extracting(IntegrityBoardRepository.BoardAttempt::attemptId)
                .containsExactly(ordered.get(0));
        assertThat(secondPage).extracting(IntegrityBoardRepository.BoardAttempt::attemptId)
                .containsExactly(ordered.get(1));
        assertThat(unfiltered).hasSize(3);
    }

    @Test
    void theBoardFindsAttemptsDrawnFromTheChallengeAndShowsTheJobStatus() {
        String variant = seedChallenge();
        String attemptId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, drawn_from_challenge_id,"
                + " repository_url, creation_datetime, grading_mode, organization_id, course_cohort_id, student_id)"
                + " VALUES (?, ?, ?, 'https://example.invalid', now(), 'AUTOMATIC', ?, 'cohort-9', 's9')",
                attemptId, variant, challenge, ORG);
        jdbc.update("INSERT INTO attempt_similarity_jobs (attempt_id, organization_id, challenge_id, variant_id,"
                + " status, tries, created_at, next_attempt_at) VALUES (?, ?, ?, ?, 'DONE', 1, now(), now())",
                attemptId, ORG, challenge, variant);

        List<IntegrityBoardRepository.BoardAttempt> rows = board.findAttempts("cohort-9", challenge, ORG, "",
                VERSION, 10);

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.attemptId()).isEqualTo(attemptId);
            assertThat(row.jobStatus()).isEqualTo("DONE");
            assertThat(row.maxSimilarity()).isNull();
            assertThat(row.submitted()).isFalse();
        });
        assertThat(queries.findJobStatus(attemptId, ORG)).contains("DONE");
        assertThat(queries.findJobStatus(attemptId, OTHER_ORG)).isEmpty();
    }

    @Test
    void theAuditTableAcceptsTheNewReadActionsAndStillRejectsUnknownOnes() {
        String attempt = attempt(ORG, "cohort-1", "s1");
        for (String action : List.of("INTEGRITY_BOARD", "SIMILARITY", "PROVENANCE", "REPLAY", "DEFENSE_POINTS",
                "SUMMARY", "TELEMETRY")) {
            jdbc.update("INSERT INTO evidence_access_audit (audit_id, attempt_id, actor_id, actor_roles, action,"
                    + " outcome, occurred_at) VALUES (?, ?, 'prof', 'ROLE_PROFESSOR', ?, 'GRANTED', ?)",
                    UUID.randomUUID(), attempt, action,
                    java.sql.Timestamp.from(Instant.now()));
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO evidence_access_audit (audit_id, attempt_id, actor_id, actor_roles, action, outcome,"
                        + " occurred_at) VALUES (?, ?, 'prof', 'ROLE_PROFESSOR', 'SOMETHING', 'GRANTED', now())",
                UUID.randomUUID(), attempt))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    private void pair(String one, String two, double score, UUID organization) {
        String first = one.compareTo(two) < 0 ? one : two;
        String second = first.equals(one) ? two : one;
        jdbc.update("INSERT INTO attempt_similarity_pairs (organization_id, challenge_id, variant_id, attempt_a_id,"
                + " attempt_b_id, score, matched_fragments, algorithm_version, computed_at)"
                + " VALUES (?, ?, ?, ?, ?, CAST(? AS numeric), CAST('[]' AS jsonb), ?, now())", organization,
                challenge, challenge, first, second, Double.toString(score), VERSION);
    }

    private String seedChallenge() {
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
                type, "b".repeat(40), ORG);
        return id;
    }

    private String attempt(UUID organization, String cohort, String student) {
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                + " grading_mode, organization_id, course_cohort_id, student_id) VALUES (?, ?,"
                + " 'https://example.invalid/attempt', now(), 'AUTOMATIC', ?, ?, ?)", attempt, challenge, organization,
                cohort, student);
        return attempt;
    }

    @Test
    void theSearchFiltersByStudentOrAttemptKeepsTheCursorAndTreatsWildcardsAsText() {
        String alpha1 = attempt(ORG, "cohort-1", "student-alpha");
        String alpha2 = attempt(ORG, "cohort-1", "STUDENT-ALPHA-2");
        String beta = attempt(ORG, "cohort-1", "student-beta");
        String percent = attempt(ORG, "cohort-1", "100%_done");
        List<String> alphas = List.of(alpha1, alpha2).stream().sorted().toList();

        List<String> bothAlphas = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 10, "alpha").stream()
                .map(IntegrityBoardRepository.BoardAttempt::attemptId).toList();
        List<String> firstOfTwo = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 1, "ALPHA").stream()
                .map(IntegrityBoardRepository.BoardAttempt::attemptId).toList();
        List<String> afterIt = board.findAttempts("cohort-1", challenge, ORG, alphas.get(0), VERSION, 10, "alpha")
                .stream().map(IntegrityBoardRepository.BoardAttempt::attemptId).toList();
        List<String> byAttempt = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 10, beta.substring(0, 8))
                .stream().map(IntegrityBoardRepository.BoardAttempt::attemptId).toList();
        List<String> literalPercent = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 10, "%_")
                .stream().map(IntegrityBoardRepository.BoardAttempt::attemptId).toList();
        List<String> everything = board.findAttempts("cohort-1", challenge, ORG, "", VERSION, 10, null).stream()
                .map(IntegrityBoardRepository.BoardAttempt::attemptId).toList();

        assertThat(bothAlphas).containsExactlyElementsOf(alphas);
        assertThat(firstOfTwo).containsExactly(alphas.get(0));
        assertThat(afterIt).containsExactly(alphas.get(1));
        assertThat(byAttempt).contains(beta);
        assertThat(literalPercent).containsExactly(percent);
        assertThat(everything).hasSize(4);
    }
}

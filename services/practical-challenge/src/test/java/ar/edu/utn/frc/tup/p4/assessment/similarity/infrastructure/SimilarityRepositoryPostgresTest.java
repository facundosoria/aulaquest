package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V137 on real PostgreSQL: the tables and their checks, the idempotent registration, the claim that never
 * runs two jobs of one variant together, the organization filter of every read and the idempotent rewrite
 * of the pairs.
 */
@SpringJUnitConfig(SimilarityRepositoryPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class SimilarityRepositoryPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(SimilarityRepositoryPostgresTest.class);

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String VERSION = "winnow-v2";
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    @Autowired
    private SimilarityRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    private String variant;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM attempt_similarity_pairs");
        jdbc.update("DELETE FROM attempt_similarity_fingerprints");
        jdbc.update("DELETE FROM attempt_similarity_jobs");
        variant = seedChallenge(ORGANIZATION);
    }

    @Test
    void migrationCreatesTheTablesWithAnOrganizationThatIsNeverNull() {
        for (String table : List.of("attempt_similarity_jobs", "attempt_similarity_fingerprints",
                "attempt_similarity_pairs")) {
            assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns"
                    + " WHERE table_name = ? AND column_name = 'organization_id'", String.class, table))
                    .as(table).isEqualTo("NO");
            assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns"
                    + " WHERE table_name = ? AND column_name = 'organization_id'", String.class, table))
                    .as(table).isNull();
        }
    }

    @Test
    void registeringTheSameAttemptTwiceKeepsOneJob() {
        String attempt = seedAttempt(variant, ORGANIZATION);

        repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW);
        repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW.plusSeconds(60));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_jobs", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT next_attempt_at FROM attempt_similarity_jobs", java.sql.Timestamp.class)
                .toInstant()).isEqualTo(NOW);
    }

    @Test
    void aJobIsClaimedOnceAndNeverTogetherWithAnotherOfTheSameVariant() {
        String first = seedAttempt(variant, ORGANIZATION);
        String second = seedAttempt(variant, ORGANIZATION);
        repository.enqueue(first, ORGANIZATION, variant, variant, NOW);
        repository.enqueue(second, ORGANIZATION, variant, variant, NOW.plusSeconds(1));

        Optional<SimilarityRepository.Job> claimed = repository.claimNext(NOW.plusSeconds(10));

        assertThat(claimed).isPresent();
        assertThat(claimed.get().attemptId()).isEqualTo(first);
        assertThat(claimed.get().tries()).isEqualTo(1);
        assertThat(repository.claimNext(NOW.plusSeconds(10))).isEmpty();
        assertThat(repository.complete(claimed.get(), SimilarityRepository.DONE, VERSION, NOW.plusSeconds(20)))
                .isTrue();
        assertThat(repository.claimNext(NOW.plusSeconds(30)).orElseThrow().attemptId()).isEqualTo(second);
    }

    @Test
    void twoWorkersClaimingAtTheSameTimeNeverTakeTwoJobsOfOneVariant() throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 25; round++) {
                jdbc.update("DELETE FROM attempt_similarity_jobs");
                String first = seedAttempt(variant, ORGANIZATION);
                String second = seedAttempt(variant, ORGANIZATION);
                repository.enqueue(first, ORGANIZATION, variant, variant, NOW);
                repository.enqueue(second, ORGANIZATION, variant, variant, NOW);
                java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(2);
                java.util.concurrent.Callable<Optional<SimilarityRepository.Job>> worker = () -> {
                    together.await();
                    return repository.claimNext(NOW.plusSeconds(10));
                };

                java.util.concurrent.Future<Optional<SimilarityRepository.Job>> one = pool.submit(worker);
                java.util.concurrent.Future<Optional<SimilarityRepository.Job>> two = pool.submit(worker);
                List<Optional<SimilarityRepository.Job>> results = List.of(one.get(30,
                        java.util.concurrent.TimeUnit.SECONDS), two.get(30, java.util.concurrent.TimeUnit.SECONDS));

                assertThat(results.stream().filter(Optional::isPresent).count()).as("round %d", round)
                        .isLessThanOrEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_jobs WHERE status = 'CLAIMED'",
                        Integer.class)).as("round %d", round).isLessThanOrEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentWorkersOfDifferentVariantsBothGetAJob() throws Exception {
        String otherVariant = seedChallenge(ORGANIZATION);
        repository.enqueue(seedAttempt(variant, ORGANIZATION), ORGANIZATION, variant, variant, NOW);
        repository.enqueue(seedAttempt(otherVariant, ORGANIZATION), ORGANIZATION, otherVariant, otherVariant, NOW);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<Optional<SimilarityRepository.Job>> worker = () -> {
                together.await();
                return repository.claimNext(NOW.plusSeconds(10));
            };
            java.util.concurrent.Future<Optional<SimilarityRepository.Job>> one = pool.submit(worker);
            java.util.concurrent.Future<Optional<SimilarityRepository.Job>> two = pool.submit(worker);

            Optional<SimilarityRepository.Job> first = one.get(30, java.util.concurrent.TimeUnit.SECONDS);
            Optional<SimilarityRepository.Job> second = two.get(30, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(first).isPresent();
            assertThat(second).isPresent();
            assertThat(first.orElseThrow().variantId()).isNotEqualTo(second.orElseThrow().variantId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aJobThatIsNotDueYetIsNotClaimedAndAStaleClaimGoesBack() {
        String attempt = seedAttempt(variant, ORGANIZATION);
        repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW.plusSeconds(600));
        assertThat(repository.claimNext(NOW)).isEmpty();

        assertThat(repository.claimNext(NOW.plusSeconds(601))).isPresent();
        assertThat(repository.releaseStaleClaims(NOW.plusSeconds(100))).isZero();
        assertThat(repository.releaseStaleClaims(NOW.plusSeconds(10_000))).isEqualTo(1);
        assertThat(repository.claimNext(NOW.plusSeconds(10_001)).orElseThrow().tries()).isEqualTo(2);
    }

    @Test
    void aFailedJobIsRetriedLaterAndGivenUpWhenItRanOutOfTries() {
        String attempt = seedAttempt(variant, ORGANIZATION);
        repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW);
        SimilarityRepository.Job first = repository.claimNext(NOW).orElseThrow();

        assertThat(repository.fail(first, false, "COMPARISON_FAILED", NOW.plusSeconds(60))).isTrue();
        assertThat(repository.claimNext(NOW.plusSeconds(30))).isEmpty();
        SimilarityRepository.Job again = repository.claimNext(NOW.plusSeconds(61)).orElseThrow();
        assertThat(repository.fail(first, true, "COMPARISON_FAILED", NOW.plusSeconds(120))).isFalse();
        assertThat(repository.fail(again, true, "COMPARISON_FAILED", NOW.plusSeconds(120))).isTrue();

        assertThat(jdbc.queryForObject("SELECT status FROM attempt_similarity_jobs", String.class))
                .isEqualTo(SimilarityRepository.FAILED);
        assertThat(jdbc.queryForObject("SELECT last_error FROM attempt_similarity_jobs", String.class))
                .isEqualTo("COMPARISON_FAILED");
        assertThat(repository.claimNext(NOW.plusSeconds(10_000))).isEmpty();
    }

    @Test
    void anAttemptOfAnotherOrganizationIsNeverReturned() {
        String attempt = seedAttempt(variant, ORGANIZATION);

        assertThat(repository.findAttempt(attempt, ORGANIZATION)).isPresent();
        assertThat(repository.findAttempt(attempt, OTHER_ORGANIZATION)).isEmpty();
    }

    @Test
    void theFingerprintsOfAVariantStayInsideTheOrganizationAndCarryTheirStudent() {
        String mine = seedAttempt(variant, ORGANIZATION, "student-1");
        String sameOrganization = seedAttempt(variant, ORGANIZATION, null);
        String otherOrganization = seedAttempt(variant, OTHER_ORGANIZATION, "student-1");
        SimilarityRepository.Job job = claimed(mine, ORGANIZATION, variant);
        repository.saveFingerprints(job, VERSION, 300, "{}", NOW);
        repository.saveFingerprints(claimed(sameOrganization, ORGANIZATION, variant),
                VERSION, 250, "{\"files\":[]}", NOW);
        repository.saveFingerprints(claimed(otherOrganization, OTHER_ORGANIZATION, variant), VERSION, 250, "{}", NOW);
        repository.saveFingerprints(job, "winnow-v1", 300, "{}", NOW);

        List<SimilarityRepository.SerializedFingerprints> variantPrints = repository.findCohort(job, VERSION);

        assertThat(variantPrints).extracting(SimilarityRepository.SerializedFingerprints::attemptId)
                .containsExactlyInAnyOrder(mine, sameOrganization);
        assertThat(variantPrints).filteredOn(row -> row.attemptId().equals(mine)).singleElement()
                .satisfies(row -> assertThat(row.studentId()).isEqualTo("student-1"));
        assertThat(variantPrints).filteredOn(row -> row.attemptId().equals(sameOrganization)).singleElement()
                .satisfies(row -> {
                    assertThat(row.studentId()).isNull();
                    assertThat(row.effectiveTokens()).isEqualTo(250);
                });
    }

    @Test
    void finishedJobsOfAnotherAlgorithmGoBackToTheQueueAndAFailedOneDoesNot() {
        String old = seedAttempt(variant, ORGANIZATION);
        String current = seedAttempt(variant, ORGANIZATION);
        String failed = seedAttempt(variant, ORGANIZATION);
        for (String attempt : List.of(old, current, failed)) {
            repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW);
        }
        jdbc.update("UPDATE attempt_similarity_jobs SET status = 'DONE', tries = 1 WHERE attempt_id = ?", old);
        jdbc.update("UPDATE attempt_similarity_jobs SET status = 'SKIPPED', algorithm_version = ? WHERE attempt_id = ?",
                VERSION, current);
        jdbc.update("UPDATE attempt_similarity_jobs SET status = 'FAILED' WHERE attempt_id = ?", failed);

        assertThat(repository.requeueOutdated(VERSION, 10, NOW.plusSeconds(5))).isEqualTo(1);

        assertThat(jdbc.queryForObject("SELECT status FROM attempt_similarity_jobs WHERE attempt_id = ?",
                String.class, old)).isEqualTo(SimilarityRepository.PENDING);
        assertThat(jdbc.queryForObject("SELECT tries FROM attempt_similarity_jobs WHERE attempt_id = ?",
                Integer.class, old)).isZero();
        assertThat(jdbc.queryForObject("SELECT algorithm_version FROM attempt_similarity_jobs WHERE attempt_id = ?",
                String.class, current)).isEqualTo(VERSION);
        assertThat(repository.requeueOutdated(VERSION, 10, NOW.plusSeconds(5))).isZero();
    }

    @Test
    void theRequeueIsBoundedByItsLimit() {
        for (int index = 0; index < 3; index++) {
            String attempt = seedAttempt(variant, ORGANIZATION);
            repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW);
            jdbc.update("UPDATE attempt_similarity_jobs SET status = 'DONE', algorithm_version = 'winnow-v1'"
                    + " WHERE attempt_id = ?", attempt);
        }

        assertThat(repository.requeueOutdated(VERSION, 2, NOW)).isEqualTo(2);
        assertThat(repository.requeueOutdated(VERSION, 2, NOW)).isEqualTo(1);
    }

    @Test
    void aJobWhoseClaimWasReleasedWritesNothingAndCannotCloseTheJob() {
        String attempt = seedAttempt(variant, ORGANIZATION);
        String other = seedAttempt(variant, ORGANIZATION);
        repository.enqueue(attempt, ORGANIZATION, variant, variant, NOW);
        SimilarityRepository.Job stale = repository.claimNext(NOW).orElseThrow();
        repository.releaseStaleClaims(NOW.plusSeconds(1));
        SimilarityRepository.Job current = repository.claimNext(NOW.plusSeconds(5)).orElseThrow();

        assertThatThrownBy(() -> repository.saveFingerprints(stale, VERSION, 300, "{}", NOW))
                .isInstanceOf(SimilarityRepository.LostClaimException.class);
        assertThatThrownBy(() -> repository.replaceCohortPairs(stale, VERSION, List.of(ordered(attempt, other, 0.5,
                "[]")), NOW)).isInstanceOf(SimilarityRepository.LostClaimException.class);
        assertThatThrownBy(() -> repository.forgetAttempt(stale, VERSION))
                .isInstanceOf(SimilarityRepository.LostClaimException.class);
        assertThat(repository.complete(stale, SimilarityRepository.DONE, VERSION, NOW)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_pairs", Integer.class)).isZero();
        repository.saveFingerprints(current, VERSION, 300, "{}", NOW);
        assertThat(repository.complete(current, SimilarityRepository.DONE, VERSION, NOW)).isTrue();
    }

    @Test
    void theCohortOfTheJobBoundsTheFingerprintsReadAndThePairsRewritten() {
        String mine = seedAttempt(variant, ORGANIZATION, "student-1", "cohort-1");
        String classmate = seedAttempt(variant, ORGANIZATION, "student-2", "cohort-1");
        String otherCohort = seedAttempt(variant, ORGANIZATION, "student-3", "cohort-2");
        String otherCohortToo = seedAttempt(variant, ORGANIZATION, "student-4", "cohort-2");
        SimilarityRepository.Job job = claimed(mine, ORGANIZATION, variant);
        for (String attempt : List.of(mine, classmate, otherCohort, otherCohortToo)) {
            repository.saveFingerprints(claimed(attempt, ORGANIZATION, variant), VERSION, 300, "{}", NOW);
        }
        repository.replaceCohortPairs(claimed(otherCohort, ORGANIZATION, variant), VERSION,
                List.of(ordered(otherCohort, otherCohortToo, 0.5, "[]")), NOW);
        repository.replaceCohortPairs(job, VERSION, List.of(ordered(mine, classmate, 0.6, "[]")), NOW);

        assertThat(repository.findCohort(job, VERSION)).extracting(SimilarityRepository.SerializedFingerprints::attemptId)
                .containsExactlyInAnyOrder(mine, classmate);
        assertThat(repository.findCohortFragments(job, VERSION)).containsOnlyKeys(
                SimilarityRepository.pairKey(mine, classmate));
        repository.replaceCohortPairs(job, VERSION, List.of(), NOW);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_pairs", Integer.class)).isEqualTo(1);
    }

    @Test
    void savingFingerprintsAgainReplacesThem() {
        String attempt = seedAttempt(variant, ORGANIZATION);
        SimilarityRepository.Job job = claimed(attempt, ORGANIZATION, variant);
        repository.saveFingerprints(job, VERSION, 100, "{\"a\":1}", NOW);
        repository.saveFingerprints(job, VERSION, 200, "{\"a\":2}", NOW.plusSeconds(5));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_fingerprints", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT effective_tokens FROM attempt_similarity_fingerprints",
                Integer.class)).isEqualTo(200);
    }

    @Test
    void theCohortPairsAreRewrittenInOrderWithoutDuplicatesAndKeepTheirFragmentsByKey() {
        String one = seedAttempt(variant, ORGANIZATION);
        String two = seedAttempt(variant, ORGANIZATION);
        String smaller = one.compareTo(two) < 0 ? one : two;
        String larger = smaller.equals(one) ? two : one;
        SimilarityRepository.Job job = claimed(larger, ORGANIZATION, variant);

        assertThatThrownBy(() -> repository.replaceCohortPairs(job, VERSION, List.of(
                new SimilarityRepository.CohortPair(larger, smaller, 0.8, "[]")), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        repository.replaceCohortPairs(job, VERSION, List.of(new SimilarityRepository.CohortPair(smaller, larger,
                0.8, "[{\"file_a\":\"A.java\"}]")), NOW);
        assertThat(repository.findCohortFragments(job, VERSION))
                .containsEntry(SimilarityRepository.pairKey(larger, smaller), "[{\"file_a\": \"A.java\"}]");
        repository.replaceCohortPairs(job, VERSION, List.of(new SimilarityRepository.CohortPair(smaller, larger,
                0.9, "[]")), NOW.plusSeconds(5));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_pairs", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT attempt_a_id FROM attempt_similarity_pairs", String.class))
                .isEqualTo(smaller);
        assertThat(jdbc.queryForObject("SELECT attempt_b_id FROM attempt_similarity_pairs", String.class))
                .isEqualTo(larger);
        assertThat(jdbc.queryForObject("SELECT score FROM attempt_similarity_pairs", Double.class)).isEqualTo(0.9);
        repository.replaceCohortPairs(job, VERSION, List.of(), NOW.plusSeconds(10));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_pairs", Integer.class)).isZero();
    }

    @Test
    void rewritingAVariantLeavesOtherVariantsOrganizationsAndVersionsAlone() {
        String otherVariant = seedChallenge(ORGANIZATION);
        String one = seedAttempt(variant, ORGANIZATION);
        String two = seedAttempt(variant, ORGANIZATION);
        String three = seedAttempt(otherVariant, ORGANIZATION);
        String four = seedAttempt(otherVariant, ORGANIZATION);
        SimilarityRepository.Job job = claimed(one, ORGANIZATION, variant);
        SimilarityRepository.Job other = claimed(three, ORGANIZATION, otherVariant);
        repository.replaceCohortPairs(other, VERSION, List.of(ordered(three, four, 0.5,
                "[]")), NOW);
        repository.replaceCohortPairs(job, "winnow-v1", List.of(ordered(one, two, 0.5, "[]")), NOW);

        repository.replaceCohortPairs(job, VERSION, List.of(), NOW);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_pairs", Integer.class)).isEqualTo(2);
    }

    @Test
    void forgettingAnAttemptDropsItsFingerprintsAndPairsOfThatVersionOnly() {
        String one = seedAttempt(variant, ORGANIZATION);
        String two = seedAttempt(variant, ORGANIZATION);
        String three = seedAttempt(variant, ORGANIZATION);
        SimilarityRepository.Job job = claimed(one, ORGANIZATION, variant);
        repository.saveFingerprints(job, VERSION, 300, "{}", NOW);
        repository.saveFingerprints(job, "winnow-v1", 300, "{}", NOW);
        repository.replaceCohortPairs(job, VERSION, List.of(ordered(one, two, 0.5, "[]"),
                ordered(two, three, 0.5, "[]")), NOW);

        repository.forgetAttempt(job, VERSION);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_fingerprints", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_similarity_pairs", Integer.class)).isEqualTo(1);
    }

    @Test
    void theDatabaseRejectsAnUnorderedPairAndAScoreOutOfRange() {
        String one = seedAttempt(variant, ORGANIZATION);
        String two = seedAttempt(variant, ORGANIZATION);
        String smaller = one.compareTo(two) < 0 ? one : two;
        String larger = smaller.equals(one) ? two : one;

        assertThatThrownBy(() -> insertPair(larger, smaller, "0.5")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertPair(smaller, larger, "1.5")).isInstanceOf(DataAccessException.class);
        insertPair(smaller, larger, "0.5");
        assertThatThrownBy(() -> insertPair(smaller, larger, "0.6")).isInstanceOf(DataAccessException.class);
    }

    private SimilarityRepository.Job claimed(String attempt, UUID organization, String variantId) {
        jdbc.update("INSERT INTO attempt_similarity_jobs (attempt_id, organization_id, challenge_id, variant_id, status,"
                + " tries, created_at, next_attempt_at, claimed_at) VALUES (?, ?, ?, ?, 'CLAIMED', 1, ?, ?, ?)"
                + " ON CONFLICT (attempt_id) DO UPDATE SET status = 'CLAIMED', claimed_at = EXCLUDED.claimed_at",
                attempt, organization, variantId, variantId, java.sql.Timestamp.from(NOW),
                java.sql.Timestamp.from(NOW), java.sql.Timestamp.from(NOW));
        return new SimilarityRepository.Job(attempt, organization, variantId, variantId, 1, NOW);
    }

    private static SimilarityRepository.CohortPair ordered(String one, String two, double score, String fragments) {
        return one.compareTo(two) < 0 ? new SimilarityRepository.CohortPair(one, two, score, fragments)
                : new SimilarityRepository.CohortPair(two, one, score, fragments);
    }

    private void insertPair(String first, String second, String score) {
        jdbc.update("INSERT INTO attempt_similarity_pairs (organization_id, challenge_id, variant_id, attempt_a_id,"
                + " attempt_b_id, score, matched_fragments, algorithm_version, computed_at)"
                + " VALUES (?, ?, ?, ?, ?, CAST(? AS numeric), CAST('[]' AS jsonb), ?, now())", ORGANIZATION, variant,
                variant, first, second, score, VERSION);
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

    private String seedAttempt(String challengeId, UUID organization) {
        return seedAttempt(challengeId, organization, null);
    }

    private String seedAttempt(String challengeId, UUID organization, String student) {
        return seedAttempt(challengeId, organization, student, null);
    }

    private String seedAttempt(String challengeId, UUID organization, String student, String cohort) {
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                + " grading_mode, organization_id, submitted_sha, student_id, course_cohort_id) VALUES (?, ?,"
                + " 'https://example.invalid/attempt', now(), 'AUTOMATIC', ?, ?, ?, ?)", attempt, challengeId,
                organization, "c".repeat(40), student, cohort);
        return attempt;
    }

    @Configuration
    @EnableTransactionManagement
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        SimilarityRepository repository(JdbcTemplate template) {
            return new SimilarityRepository(template);
        }
    }
}

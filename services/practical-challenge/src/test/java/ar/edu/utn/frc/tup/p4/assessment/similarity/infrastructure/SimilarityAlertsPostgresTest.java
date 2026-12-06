package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The similarity alerts of the integrity summary on real PostgreSQL: a submitted attempt whose highest similarity
 * reaches the threshold is an alert, counted per challenge with the challenge id of the attempt summary.
 */
@Testcontainers(disabledWithoutDocker = true)
class SimilarityAlertsPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(SimilarityAlertsPostgresTest.class);
    private static final UUID ORG = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER_ORG = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String VERSION = "winnow-v1";
    private static final double THRESHOLD = 0.6;
    private static final String COHORT = "cohort-alerts";

    private static JdbcTemplate jdbc;
    private static IntegrityBoardRepository board;

    private String challenge;

    @BeforeEach
    void seed() {
        if (jdbc == null) {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            jdbc = new JdbcTemplate(source);
            board = new IntegrityBoardRepository(jdbc);
        }
        jdbc.update("DELETE FROM attempt_similarity_pairs");
        jdbc.update("DELETE FROM attempts WHERE course_cohort_id = ?", COHORT);
        challenge = seedChallenge(null);
    }

    @Test
    void onlySubmittedAttemptsReachingTheThresholdAreCounted() {
        String high = attempt(challenge, ORG, "s1", true);
        String low = attempt(challenge, ORG, "s2", true);
        String draft = attempt(challenge, ORG, "s3", false);
        String partner = attempt(challenge, ORG, "s4", true);
        pair(high, partner, 0.9, ORG);
        pair(low, attempt(challenge, ORG, "s5", false), 0.3, ORG);
        pair(draft, partner, 0.95, ORG);

        // high and partner reach it; low stays below and the draft was never submitted.
        assertThat(board.countAlertsByChallenge(COHORT, ORG, VERSION, THRESHOLD))
                .containsExactly(new IntegrityBoardRepository.ChallengeAlerts(challenge, 2));
    }

    @Test
    void alertsGroupByTheMotorChallengeOfTheRow() {
        String withMotorId = seedChallenge("motor-challenge-7");
        pair(attempt(withMotorId, ORG, "s1", true), attempt(challenge, ORG, "s2", true), 0.8, ORG);

        assertThat(board.countAlertsByChallenge(COHORT, ORG, VERSION, THRESHOLD)).containsExactlyInAnyOrder(
                new IntegrityBoardRepository.ChallengeAlerts("motor-challenge-7", 1),
                new IntegrityBoardRepository.ChallengeAlerts(challenge, 1));
    }

    @Test
    void alertsHonourTheOrganizationOnlyWhenEnforced() {
        pair(attempt(challenge, ORG, "s1", true), attempt(challenge, ORG, "s2", true), 0.7, ORG);
        pair(attempt(challenge, OTHER_ORG, "s3", true), attempt(challenge, OTHER_ORG, "s4", true), 0.7, OTHER_ORG);

        assertThat(board.countAlertsByChallenge(COHORT, ORG, VERSION, THRESHOLD)).singleElement()
                .satisfies(row -> assertThat(row.total()).isEqualTo(2));
        assertThat(board.countAlertsByChallenge(COHORT, null, VERSION, THRESHOLD)).singleElement()
                .satisfies(row -> assertThat(row.total()).isEqualTo(4));
    }

    private void pair(String one, String two, double score, UUID organization) {
        String first = one.compareTo(two) < 0 ? one : two;
        String second = first.equals(one) ? two : one;
        jdbc.update("INSERT INTO attempt_similarity_pairs (organization_id, challenge_id, variant_id, attempt_a_id,"
                + " attempt_b_id, score, matched_fragments, algorithm_version, computed_at)"
                + " VALUES (?, ?, ?, ?, ?, CAST(? AS numeric), CAST('[]' AS jsonb), ?, now())", organization,
                challenge, challenge, first, second, Double.toString(score), VERSION);
    }

    private String seedChallenge(String motorChallengeId) {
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
                + "organization_id,challenge_id) VALUES (?, ?, 'test', 'https://example.invalid', 'sha', ?, now(), 1,"
                + " ?, ?)", id, type, "b".repeat(40), ORG, motorChallengeId);
        return id;
    }

    private String attempt(String practicalChallenge, UUID organization, String student, boolean submitted) {
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                + " grading_mode, organization_id, course_cohort_id, student_id, submission_datetime) VALUES (?, ?,"
                + " 'https://example.invalid/attempt', now(), 'AUTOMATIC', ?, ?, ?, "
                + (submitted ? "now()" : "NULL") + ")", attempt, practicalChallenge, organization, COHORT, student);
        return attempt;
    }
}

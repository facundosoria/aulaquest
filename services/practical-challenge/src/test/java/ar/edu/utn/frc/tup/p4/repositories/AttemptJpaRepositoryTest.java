package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class AttemptJpaRepositoryTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String ATTEMPT_ID = "attempt-1";
    private static final UUID ORGANIZATION = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID FOREIGN_ORGANIZATION = UUID.fromString("30000000-0000-4000-8000-000000000002");

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void seedChallenge() {
        jdbc.update("insert into languages (language_id, name) values ('lang-1', 'JAVA')");
        jdbc.update("insert into profiles (profile_id, name, language_id, version, is_active) "
                + "values ('profile-1', 'Java', 'lang-1', 1, true)");
        jdbc.update("insert into challenge_types (challenge_type_id, profile_id, modification_datetime, version, "
                + "is_active, allow_multifile, frontend_kind) "
                + "values ('type-1', 'profile-1', now(), 1, true, false, 'NONE')");
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, organization_id, "
                + "provisioning_status, provisioning_attempts) values (?, 'challenge-1', 'type-1', 'statement', "
                + "'https://git.test/org/challenge', 'suma-prof', 'professor-1', now(), 1, ?, 'READY', 0)",
                CHALLENGE_ID, ORGANIZATION);
    }

    @Test
    void teacherQueriesFilterByOrganizationAndAuthorizedCohortsInTheDatabase() {
        PracticalChallengeEntity challenge = challenges.findById(CHALLENGE_ID).orElseThrow();
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, "
                + "organization_id, provisioning_status, provisioning_attempts) values ('foreign-challenge', "
                + "'foreign', 'type-1', 'statement', 'https://git.test/org/foreign', 'foreign', 'teacher', "
                + "now(), 1, ?, 'READY', 0)", FOREIGN_ORGANIZATION);
        PracticalChallengeEntity foreign = challenges.findById("foreign-challenge").orElseThrow();
        attempts.saveAllAndFlush(List.of(attempt("visible", ORGANIZATION, "taught", challenge),
                attempt("also-visible", ORGANIZATION, "taught", challenge),
                attempt("other-cohort", ORGANIZATION, "other", challenge),
                attempt("foreign", FOREIGN_ORGANIZATION, "taught", foreign),
                attempt("mismatched-root", ORGANIZATION, "corrupt", foreign)));
        entityManager.clear();

        assertThat(attempts.findDistinctCohortsByOrganizationId(ORGANIZATION))
                .containsExactlyInAnyOrder("taught", "other");
        assertThat(attempts.findTeacherAttempts(ORGANIZATION, List.of("taught")))
                .extracting(AttemptEntity::getId).containsExactlyInAnyOrder("visible", "also-visible");
    }

    private static AttemptEntity attempt(String id, UUID organization, String cohort,
            PracticalChallengeEntity challenge) {
        return AttemptEntity.builder().id(id).organizationId(organization).courseCohortId(cohort)
                .practicalChallenge(challenge).studentId("student-1").creationDatetime(Instant.now()).build();
    }

    @Test
    void persistsTheImmutableReadableNameAndOrdinal() {
        PracticalChallengeEntity challenge = challenges.findById(CHALLENGE_ID).orElseThrow();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .organizationId(ORGANIZATION)
                .practicalChallenge(challenge)
                .studentId("student-1")
                .creationDatetime(Instant.now())
                .build();
        attempt.recordRepositoryName("suma-prof-AbC-2", 2);

        attempts.saveAndFlush(attempt);
        entityManager.clear();

        AttemptEntity stored = attempts.findById(ATTEMPT_ID).orElseThrow();
        assertThat(stored.getRepositoryName()).isEqualTo("suma-prof-AbC-2");
        assertThat(stored.getAttemptOrdinal()).isEqualTo(2);
    }
}

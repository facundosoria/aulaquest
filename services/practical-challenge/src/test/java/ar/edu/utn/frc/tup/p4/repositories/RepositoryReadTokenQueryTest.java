package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolated JPQL check of the read-token candidate prefilter: the bounded,
 * escaped suffix must return only the exact repository path, case-insensitively,
 * for both the attempt and the challenge tables.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class RepositoryReadTokenQueryTest {

    private static final PageRequest WINDOW = PageRequest.of(0, 51);

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypes;

    private ChallengeTypeEntity challengeType;

    @BeforeEach
    void createCatalog() {
        LanguageEntity language = languages.save(LanguageEntity.builder().id("java").name("JAVA").build());
        ProfileEntity profile = profiles.save(ProfileEntity.builder().id("java-io-v1")
                .name("java-input-output").language(language).version(1).active(true).build());
        challengeType = challengeTypes.save(ChallengeTypeEntity.builder().id("algorithms-auto-tests-v1")
                .profile(profile).modificationDatetime(Instant.now()).version(1).active(true)
                .allowMultifile(true).build());
    }

    @Test
    void attemptQueryMatchesTheExactSuffixCaseInsensitively() {
        attempt("https://github.com/Cohort-Org/attempt-repo");
        attempt("https://github.com/Other-Org/attempt-repo");
        attempt("https://github.com/Cohort-Org/other-repo");

        assertThat(attempts.findCandidatesByRepositoryFullName("%/cohort-org/attempt-repo", WINDOW))
                .extracting(AttemptEntity::getRepositoryUrl)
                .containsExactly("https://github.com/Cohort-Org/attempt-repo");
    }

    @Test
    void attemptQueryTreatsAnEscapedUnderscoreLiterally() {
        attempt("https://github.com/org/repo_name");
        attempt("https://github.com/org/repoXname");

        assertThat(attempts.findCandidatesByRepositoryFullName("%/org/repo!_name", WINDOW))
                .extracting(AttemptEntity::getRepositoryUrl)
                .containsExactly("https://github.com/org/repo_name");
    }

    @Test
    void attemptQueryHonorsTheBoundedWindow() {
        attempt("https://github.com/org/repo");
        attempt("https://github.com/org/repo");
        attempt("https://github.com/org/repo");

        assertThat(attempts.findCandidatesByRepositoryFullName("%/org/repo", PageRequest.of(0, 2))).hasSize(2);
    }

    @Test
    void challengeQueryMatchesTheExactSuffixCaseInsensitively() {
        challenge("https://github.com/Global-Org/template-repo");
        challenge("https://github.com/Other-Org/template-repo");
        challenge("https://github.com/Global-Org/other-repo");

        assertThat(challenges.findCandidatesByRepositoryFullName("%/global-org/template-repo", WINDOW))
                .extracting(PracticalChallengeEntity::getRepositoryUrl)
                .containsExactly("https://github.com/Global-Org/template-repo");
    }

    @Test
    void challengeQueryTreatsAnEscapedUnderscoreLiterally() {
        challenge("https://github.com/org/template_name");
        challenge("https://github.com/org/templateXname");

        assertThat(challenges.findCandidatesByRepositoryFullName("%/org/template!_name", WINDOW))
                .extracting(PracticalChallengeEntity::getRepositoryUrl)
                .containsExactly("https://github.com/org/template_name");
    }

    private void attempt(String repositoryUrl) {
        PracticalChallengeEntity challenge = challenges.save(challenge("https://github.com/org/template"));
        attempts.save(AttemptEntity.builder().id(UUID.randomUUID().toString())
                .practicalChallenge(challenge).repositoryUrl(repositoryUrl)
                .creationDatetime(Instant.now()).studentId("student-1").build());
    }

    private PracticalChallengeEntity challenge(String repositoryUrl) {
        return challenges.save(PracticalChallengeEntity.builder().id(UUID.randomUUID().toString())
                .challengeId(UUID.randomUUID().toString()).challengeType(challengeType)
                .statement("Read two numbers and print their sum.").repositoryUrl(repositoryUrl)
                .creationDatetime(Instant.now()).version(1).build());
    }
}

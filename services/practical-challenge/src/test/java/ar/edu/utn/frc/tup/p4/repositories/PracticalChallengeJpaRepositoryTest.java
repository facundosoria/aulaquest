package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class PracticalChallengeJpaRepositoryTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final java.util.UUID ORGANIZATION_ID =
            java.util.UUID.fromString("7e570000-0000-4000-8000-000000000001");

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private JdbcTemplate jdbc;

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
                + "'https://git.test/org/challenge', 'suma-prof', 'professor-1', now(), 1, '7e570000-0000-4000-8000-000000000001', 'READY', 0)",
                CHALLENGE_ID);
    }

    @Test
    void locksAndReadsTheChallengeWithItsRepositorySlug() {
        PracticalChallengeEntity challenge = challenges.findByIdForUpdate(CHALLENGE_ID).orElseThrow();

        assertThat(challenge.getRepositorySlug()).isEqualTo("suma-prof");
    }

    @Test
    void countsEveryRowOfEachRequestedPoolWhoeverCreatedIt() {
        insertVariantOfChallengeOneByAnotherTeacher();
        insertBaseWithoutChallengeId("challenge-2");

        Map<String, Long> counts = challenges.countPoolRows(List.of(CHALLENGE_ID, "challenge-2"), ORGANIZATION_ID).stream()
                .collect(Collectors.toMap(row -> (String) row[0], row -> (Long) row[1]));

        assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of(CHALLENGE_ID, 2L, "challenge-2", 1L));
    }

    @Test
    void countsOnlyTheRequestedPools() {
        insertVariantOfChallengeOneByAnotherTeacher();
        insertBaseWithoutChallengeId("challenge-2");

        List<Object[]> rows = challenges.countPoolRows(List.of("challenge-2"), ORGANIZATION_ID);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)[0]).isEqualTo("challenge-2");
        assertThat(rows.get(0)[1]).isEqualTo(1L);
    }

    private void insertVariantOfChallengeOneByAnotherTeacher() {
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, organization_id, "
                + "provisioning_status, provisioning_attempts) values ('variant-1', 'challenge-1', 'type-1', "
                + "'statement', 'https://git.test/org/variant', 'suma-prof-2', 'professor-2', now(), 1, '7e570000-0000-4000-8000-000000000001', 'READY', 0)");
    }

    /** Inserts a pool base row, which has no challenge id of its own. */
    private void insertBaseWithoutChallengeId(String id) {
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, organization_id, "
                + "provisioning_status, provisioning_attempts) values (?, null, 'type-1', 'statement', "
                + "'https://git.test/org/other', 'suma-otro', 'professor-1', now(), 1, '7e570000-0000-4000-8000-000000000001', 'READY', 0)", id);
}

    @Test
    void clearsTheRefactoringHashOnlyWhenTheCallerSaysTheStarterChanged() {
        jdbc.update("update practical_challenges set version_commit_sha = 'v1', "
                + "tests_version_commit_sha = 't1', refactoring_source_hash = 'hash-1' "
                + "where practical_challenge_id = ?", CHALLENGE_ID);

        assertThat(challenges.recordTemplateVersionReadModel(CHALLENGE_ID, "v1", "t1", null, false))
                .isEqualTo(1);
        assertThat(sourceHash()).isEqualTo("hash-1");

        assertThat(challenges.recordTemplateVersionReadModel(CHALLENGE_ID, "v2", "t1", null, true))
                .isEqualTo(1);
        assertThat(sourceHash()).isNull();
    }

    @Test
    void recordsTheHashOnlyWhileTheChallengeStillPointsAtTheBaselineCommits() {
        jdbc.update("update practical_challenges set version_commit_sha = 'v2', "
                + "tests_version_commit_sha = 't2' where practical_challenge_id = ?", CHALLENGE_ID);

        assertThat(challenges.recordRefactoringSourceHashIfCurrent(CHALLENGE_ID, "hash-2", "v1", "t2"))
                .isZero();
        assertThat(sourceHash()).isNull();

        assertThat(challenges.recordRefactoringSourceHashIfCurrent(CHALLENGE_ID, "hash-2", "v2", "t2"))
                .isEqualTo(1);
        assertThat(sourceHash()).isEqualTo("hash-2");
    }

    private String sourceHash() {
        return jdbc.queryForObject("select refactoring_source_hash from practical_challenges "
                + "where practical_challenge_id = ?", String.class, CHALLENGE_ID);
    }

    @Test
    void pagedQueriesFilterPoolBasesInDatabaseWithStableOrdering() {
        // Insert a variant of CHALLENGE_ID
        insertVariantOfChallengeOneByAnotherTeacher();
        // Insert another base challenge created earlier
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, organization_id, "
                + "provisioning_status, provisioning_attempts) values ('challenge-old', null, 'type-1', 'statement', "
                + "'https://git.test/org/old', 'suma-old', 'professor-1', dateadd('hour', -1, now()), 1, '7e570000-0000-4000-8000-000000000001', 'READY', 0)");

        org.springframework.data.domain.PageRequest pageRequest = org.springframework.data.domain.PageRequest.of(0, 10);
        org.springframework.data.domain.Page<PracticalChallengeEntity> page =
                challenges.findPoolBasesByUserCreatorId("professor-1", pageRequest);

        // Should return exactly CHALLENGE_ID and challenge-old (2 pool bases), excluding the variant
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(PracticalChallengeEntity::getId)
                .containsExactly(CHALLENGE_ID, "challenge-old");

        // Verify organization-scoped paged query
        org.springframework.data.domain.Page<PracticalChallengeEntity> orgPage =
                challenges.findPoolBasesByUserCreatorIdAndOrganizationId("professor-1", ORGANIZATION_ID, pageRequest);
        assertThat(orgPage.getTotalElements()).isEqualTo(2);
        assertThat(orgPage.getContent()).extracting(PracticalChallengeEntity::getId)
                .containsExactly(CHALLENGE_ID, "challenge-old");
    }

    @Test
    void pagedQueriesForCohortFilterPoolBasesInDatabase() {
        jdbc.update("update practical_challenges set course_cohort_id = 'cohort-A' where practical_challenge_id = ?", CHALLENGE_ID);
        // Insert a variant with cohort-A
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, organization_id, course_cohort_id, "
                + "provisioning_status, provisioning_attempts) values ('var-cohort', 'challenge-1', 'type-1', 'statement', "
                + "'https://git.test/org/var', 'var-slug', 'professor-2', now(), 1, '7e570000-0000-4000-8000-000000000001', 'cohort-A', 'READY', 0)");

        org.springframework.data.domain.PageRequest pageRequest = org.springframework.data.domain.PageRequest.of(0, 10);
        org.springframework.data.domain.Page<PracticalChallengeEntity> page =
                challenges.findPoolBasesByCourseCohortId("cohort-A", pageRequest);

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(CHALLENGE_ID);

        org.springframework.data.domain.Page<PracticalChallengeEntity> orgPage =
                challenges.findPoolBasesByCourseCohortIdAndOrganizationId("cohort-A", ORGANIZATION_ID, pageRequest);
        assertThat(orgPage.getTotalElements()).isEqualTo(1);
        assertThat(orgPage.getContent().get(0).getId()).isEqualTo(CHALLENGE_ID);
    }
}

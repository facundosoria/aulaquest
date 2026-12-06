package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Unit tests for {@link PracticalChallengeEntity} domain logic. */
class PracticalChallengeEntityTest {

    private static final String COURSE_ID = "course-1";
    private static final String REPO_URL = "https://github.com/org/repo";
    private static final String VERSION_SHA = "a".repeat(40);
    private static final String TESTS_SHA = "b".repeat(40);
    private static final String SANITIZED_SHA = "c".repeat(40);

    private PracticalChallengeEntity newEntity() {
        return PracticalChallengeEntity.builder()
                .challengeType(mock(ChallengeTypeEntity.class))
                .statement("Statement")
                .repositoryUrl(REPO_URL)
                .versionCommitSha(VERSION_SHA)
                .courseId(COURSE_ID)
                .creationDatetime(Instant.now())
                .version(1)
                .build();
    }

    @Test
    void motorChallengeIdFallsBackToTheRowIdWhenThereIsNoChallengeId() {
        PracticalChallengeEntity legacy = PracticalChallengeEntity.builder().id("row-1").statement("Statement")
                .challengeType(mock(ChallengeTypeEntity.class)).repositoryUrl(REPO_URL)
                .creationDatetime(Instant.now()).version(1).build();

        assertThat(legacy.motorChallengeId()).isEqualTo("row-1");
        assertThat(legacy.isPoolBase()).isTrue();
    }

    @Test
    void motorChallengeIdIsTheChallengeIdOfAVariantRow() {
        PracticalChallengeEntity variant = PracticalChallengeEntity.builder().id("variant-1")
                .challengeId("motor-1").statement("Statement").challengeType(mock(ChallengeTypeEntity.class))
                .repositoryUrl(REPO_URL).creationDatetime(Instant.now()).version(1).build();

        assertThat(variant.motorChallengeId()).isEqualTo("motor-1");
        assertThat(variant.isPoolBase()).isFalse();
    }

    @Test
    void thePoolBaseRowIsTheOneWhoseIdIsTheMotorId() {
        PracticalChallengeEntity base = PracticalChallengeEntity.builder().id("motor-1")
                .challengeId("motor-1").statement("Statement").challengeType(mock(ChallengeTypeEntity.class))
                .repositoryUrl(REPO_URL).creationDatetime(Instant.now()).version(1).build();

        assertThat(base.motorChallengeId()).isEqualTo("motor-1");
        assertThat(base.isPoolBase()).isTrue();
    }

    @Test
    void isNewReturnsTrueByDefault() {
        assertThat(newEntity().isNew()).isTrue();
    }

    @Test
    void recordVersionCommitShaUpdatesShaAndResetsSanitizedWhenDifferent() {
        var entity = newEntity();
        entity.certifySanitizedTemplateCommitSha(VERSION_SHA);

        entity.recordVersionCommitSha(TESTS_SHA);

        assertThat(entity.getVersionCommitSha()).isEqualTo(TESTS_SHA);
        assertThat(entity.getSanitizedTemplateCommitSha()).isNull();
    }

    @Test
    void recordVersionCommitShaKeepsSanitizedWhenSame() {
        var entity = newEntity();
        entity.certifySanitizedTemplateCommitSha(VERSION_SHA);

        entity.recordVersionCommitSha(VERSION_SHA);

        assertThat(entity.getSanitizedTemplateCommitSha()).isEqualTo(VERSION_SHA);
    }

    @Test
    void certifySanitizedTemplateCommitShaSetsShaWhenMatchesVersion() {
        var entity = newEntity();

        entity.certifySanitizedTemplateCommitSha(VERSION_SHA);

        assertThat(entity.getSanitizedTemplateCommitSha()).isEqualTo(VERSION_SHA);
    }

    @Test
    void certifySanitizedTemplateCommitShaThrowsWhenShaDoesNotMatchVersion() {
        var entity = newEntity();

        assertThatThrownBy(() -> entity.certifySanitizedTemplateCommitSha(SANITIZED_SHA))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only the current template version can be certified");
    }

    @Test
    void recordTestsVersionCommitShaSetsSha() {
        var entity = newEntity();

        entity.recordTestsVersionCommitSha(TESTS_SHA);

        assertThat(entity.getTestsVersionCommitSha()).isEqualTo(TESTS_SHA);
    }

    @Test
    void updateStatementSetsStatementAndResetsSanitized() {
        var entity = newEntity();
        entity.certifySanitizedTemplateCommitSha(VERSION_SHA);

        entity.updateStatement("New statement");

        assertThat(entity.getStatement()).isEqualTo("New statement");
        assertThat(entity.getSanitizedTemplateCommitSha()).isNull();
    }

    @Test
    void assignEvaluationProfileSetsProfileName() {
        var entity = newEntity();

        entity.assignEvaluationProfile("default");

        assertThat(entity.getEvaluationProfileName()).isEqualTo("default");
    }

    @Test
    void assignEvaluationProfileAcceptsNullForDefault() {
        var entity = newEntity();
        entity.assignEvaluationProfile("default");

        entity.assignEvaluationProfile(null);

        assertThat(entity.getEvaluationProfileName()).isNull();
    }

    @Test
    void recordsTheReadableRepositorySlug() {
        var entity = newEntity();

        entity.recordRepositorySlug("suma-de-enteros-prof");

        assertThat(entity.getRepositorySlug()).isEqualTo("suma-de-enteros-prof");
    }

    @Test
    void rejectsABlankOrTooLongRepositorySlug() {
        var entity = newEntity();

        assertThatThrownBy(() -> entity.recordRepositorySlug(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entity.recordRepositorySlug("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entity.recordRepositorySlug("a".repeat(76)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

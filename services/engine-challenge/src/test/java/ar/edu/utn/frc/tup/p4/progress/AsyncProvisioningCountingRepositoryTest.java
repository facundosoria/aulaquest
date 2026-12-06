package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;

/**
 * Retry-budget counting and history visibility for asynchronous practical attempts.
 *
 * <p>Uses an isolated in-memory schema: the counting predicate and the history filters are
 * plain JPQL, so the observable behavior under test is database-independent. PostgreSQL
 * migration expectations are covered by {@code FlywayMigrationTest}.
 */
@SpringBootTest(classes = ProgressWebFixture.class, properties =
        "spring.datasource.url=jdbc:h2:mem:async_provisioning_counting;DB_CLOSE_ON_EXIT=FALSE")
class AsyncProvisioningCountingRepositoryTest {

    @Autowired private AttemptRepository attempts;
    @Autowired private ChallengeRepository challenges;

    private final UUID courseId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();
    private UUID practicalId;
    private UUID theoreticalId;

    @BeforeEach
    void setUp() {
        attempts.deleteAllInBatch();
        challenges.deleteAllInBatch();
        practicalId = challenge(ChallengeType.PRACTICAL);
        theoreticalId = challenge(ChallengeType.THEORETICAL);
    }

    @Test
    @DisplayName("The budget counts legacy NULL and activated TRUE rows but excludes an explicit FALSE")
    void countsLegacyNullAndActivatedTrueAndExcludesExplicitFalse() {
        UUID student = UUID.randomUUID();
        attempt(student, practicalId, 1, AttemptStatus.FAILED, null);
        attempt(student, practicalId, 1, AttemptStatus.FAILED, Boolean.FALSE);
        attempt(student, practicalId, 1, AttemptStatus.COMPLETED, Boolean.TRUE);
        attempt(student, practicalId, 1, AttemptStatus.PROVISIONING, Boolean.FALSE);

        assertThat(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, student, practicalId, courseId, ChallengeCategory.NORMAL))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("A failed attempt excluded from the budget lets the same attempt number be reused")
    void aFailedAttemptExcludedFromTheBudgetLetsTheSameAttemptNumberBeReused() {
        UUID student = UUID.randomUUID();
        AttemptEntity failedAsync = attempt(student, practicalId, 1, AttemptStatus.FAILED, Boolean.FALSE);

        assertThat(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, student, practicalId, courseId, ChallengeCategory.NORMAL))
                .isZero();

        AttemptEntity retry = attempt(student, practicalId, 1, AttemptStatus.PROVISIONING, Boolean.FALSE);

        assertThat(retry.getAttemptNumber()).isEqualTo(failedAsync.getAttemptNumber());
        assertThat(attempts.findById(retry.getId())).isPresent();
    }

    @Test
    @DisplayName("Own paginated history hides FALSE + FAILED and keeps FALSE + PROVISIONING visible")
    void ownHistoryHidesFailedExcludedAttemptsAndKeepsPendingOnes() {
        UUID student = UUID.randomUUID();
        AttemptEntity legacyFailed = attempt(student, practicalId, 1, AttemptStatus.FAILED, null);
        AttemptEntity asyncFailed = attempt(student, practicalId, 2, AttemptStatus.FAILED, Boolean.FALSE);
        AttemptEntity asyncPending = attempt(student, practicalId, 3, AttemptStatus.PROVISIONING, Boolean.FALSE);
        AttemptEntity activated = attempt(student, practicalId, 4, AttemptStatus.COMPLETED, Boolean.TRUE);

        List<UUID> visible = attempts.findOwnHistory(student, TestOrganizations.TEST_ORGANIZATION, null, null, "", PageRequest.of(0, 10))
                .map(AttemptEntity::getId)
                .getContent();

        assertThat(visible)
                .contains(legacyFailed.getId(), asyncPending.getId(), activated.getId())
                .doesNotContain(asyncFailed.getId());
    }

    @Test
    @DisplayName("Student challenge history hides FALSE + FAILED and keeps FALSE + PROVISIONING visible")
    void challengeHistoryHidesFailedExcludedAttemptsAndKeepsPendingOnes() {
        UUID student = UUID.randomUUID();
        AttemptEntity legacyFailed = attempt(student, practicalId, 1, AttemptStatus.FAILED, null);
        AttemptEntity asyncFailed = attempt(student, practicalId, 2, AttemptStatus.FAILED, Boolean.FALSE);
        AttemptEntity asyncPending = attempt(student, practicalId, 3, AttemptStatus.PROVISIONING, Boolean.FALSE);
        AttemptEntity activated = attempt(student, practicalId, 4, AttemptStatus.COMPLETED, Boolean.TRUE);

        List<UUID> visible = attempts
                .findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION, student, practicalId, courseId)
                .stream()
                .map(AttemptEntity::getId)
                .toList();

        assertThat(visible)
                .contains(legacyFailed.getId(), asyncPending.getId(), activated.getId())
                .doesNotContain(asyncFailed.getId());
    }

    @Test
    @DisplayName("The provisioning sweep only reads pending practical attempts still marked FALSE")
    void provisioningCandidatesOnlyIncludePendingPracticalAttemptsMarkedFalse() {
        UUID pendingPractical = UUID.randomUUID();
        attempt(pendingPractical, practicalId, 1, AttemptStatus.PROVISIONING, Boolean.FALSE);
        attempt(UUID.randomUUID(), practicalId, 1, AttemptStatus.PROVISIONING, Boolean.TRUE);
        attempt(UUID.randomUUID(), practicalId, 1, AttemptStatus.PROVISIONING, null);
        attempt(UUID.randomUUID(), theoreticalId, 1, AttemptStatus.PROVISIONING, Boolean.FALSE);
        AttemptEntity reconciliation = attempt(UUID.randomUUID(), practicalId, 1, AttemptStatus.PROVISIONING, Boolean.FALSE);
        reconciliation.setReleaseReconciliationRequired(true);
        attempts.saveAndFlush(reconciliation);
        AttemptEntity deleted = attempt(UUID.randomUUID(), practicalId, 1, AttemptStatus.PROVISIONING, Boolean.FALSE);
        deleted.setDeletedAt(LocalDateTime.now());
        attempts.saveAndFlush(deleted);

        List<UUID> candidates = attempts.findAsyncProvisioningCandidates(null, PageRequest.of(0, 20))
                .getContent()
                .stream()
                .map(AttemptEntity::getStudentId)
                .toList();

        assertThat(candidates).containsExactly(pendingPractical);
    }

    private UUID challenge(ChallengeType type) {
        UUID id = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .authorId(authorId)
                .type(type)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build());
        return id;
    }

    private AttemptEntity attempt(UUID studentId, UUID challengeId, Integer number, AttemptStatus status,
            Boolean countsTowardBudget) {
        return attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(UUID.randomUUID())
                .courseId(courseId)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(number)
                .status(status)
                .countsTowardBudget(countsTowardBudget)
                .isLate(Boolean.FALSE)
                .isMandatory(Boolean.FALSE)
                .startedAt(LocalDateTime.now())
                .createdBy(studentId)
                .createdAt(LocalDateTime.now())
                .build());
    }
}

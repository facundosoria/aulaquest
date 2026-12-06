package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.GradeRevisionQueries;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptOutcomeViews;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** PostgreSQL view tests verifying eager fetching and batch rectification summaries without OSIV. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class AttemptRectificationViewPostgresTest {
    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(AttemptRectificationViewPostgresTest.class);

    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private AttemptRepository attempts;
    @Autowired private AttemptGradeRevisionRepository revisions;
    @Autowired private GradeRevisionQueries revisionQueries;
    @Autowired private AttemptOutcomeViews outcomeViews;
    @Autowired private TransactionTemplate transactions;
    @Autowired private EntityManager entityManager;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @Test
    void reloadsSummaryAndBatchViewsWithoutLazyInitializationException() {
        UUID attemptAppliedWithPending = UUID.randomUUID();
        UUID attemptConflictOnly = UUID.randomUUID();
        UUID attemptNoRevisions = UUID.randomUUID();
        UUID attemptInheritedGlobal = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-18T00:00:00Z");

        transactions.executeWithoutResult(status -> {
            UUID studentId = UUID.randomUUID();
            UUID challengeId = UUID.randomUUID();
            UUID versionId = UUID.randomUUID();
            LocalDateTime localNow = LocalDateTime.of(2026, 11, 18, 0, 0);
            challenges.saveAndFlush(ChallengeEntity.builder()
                    .id(challengeId)
                    .organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .authorId(studentId)
                    .type(ChallengeType.PRACTICAL)
                    .status(ChallengeStatus.PUBLISHED)
                    .currentVersion(1)
                    .createdBy(studentId)
                    .createdAt(localNow)
                    .build());
            versions.saveAndFlush(ChallengeVersionEntity.builder()
                    .id(versionId)
                    .challengeId(challengeId)
                    .versionNumber(1)
                    .title("Practical Challenge")
                    .difficulty(ChallengeDifficulty.MEDIUM)
                    .mandatory(true)
                    .retries(2)
                    .approvalThreshold(60)
                    .createdBy(studentId)
                    .createdAt(localNow)
                    .build());
            saveAttempt(attemptAppliedWithPending, challengeId, versionId, studentId, 1, localNow);
            saveAttempt(attemptConflictOnly, challengeId, versionId, studentId, 2, localNow);
            saveAttempt(attemptNoRevisions, challengeId, versionId, studentId, 3, localNow);
            saveAttempt(attemptInheritedGlobal, challengeId, versionId, studentId, 4, localNow);

            AttemptGradeRevisionEntity appliedRev = AttemptGradeRevisionEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptAppliedWithPending)
                    .source("PRACTICAL")
                    .sourceRevision(2)
                    .sourceAuditId("audit-2")
                    .sourceEventId(UUID.randomUUID())
                    .previousQuality(new BigDecimal("56.00"))
                    .quality(new BigDecimal("80.00"))
                    .rectifiedAt(now)
                    .receivedAt(now)
                    .minimumsWaived(false)
                    .applicationStatus(AttemptGradeRectification.APPLIED)
                    .build();
            appliedRev.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                    .criterionId("c1")
                    .kind("CRITERION")
                    .label("Tests")
                    .weight(new BigDecimal("60"))
                    .effectiveWeight(new BigDecimal("60"))
                    .score(new BigDecimal("80"))
                    .contribution(new BigDecimal("48.00"))
                    .minimum(new BigDecimal("50"))
                    .minimumMet(Boolean.TRUE)
                    .notApplicable(false)
                    .source("DETERMINISTIC")
                    .build());
            revisions.saveAndFlush(appliedRev);

            AttemptGradeRevisionEntity pendingRev = AttemptGradeRevisionEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptAppliedWithPending)
                    .source("PRACTICAL")
                    .sourceRevision(3)
                    .sourceAuditId("audit-3")
                    .sourceEventId(UUID.randomUUID())
                    .previousQuality(new BigDecimal("80.00"))
                    .quality(new BigDecimal("90.00"))
                    .rectifiedAt(now.plusSeconds(30))
                    .receivedAt(now.plusSeconds(30))
                    .minimumsWaived(false)
                    .applicationStatus(AttemptGradeRectification.PENDING)
                    .build();
            revisions.saveAndFlush(pendingRev);

            AttemptGradeRevisionEntity conflictRev = AttemptGradeRevisionEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptConflictOnly)
                    .source("PRACTICAL")
                    .sourceRevision(2)
                    .sourceAuditId("audit-c1")
                    .sourceEventId(UUID.randomUUID())
                    .previousQuality(new BigDecimal("50.00"))
                    .quality(new BigDecimal("70.00"))
                    .rectifiedAt(now)
                    .receivedAt(now)
                    .minimumsWaived(false)
                    .applicationStatus(AttemptGradeRectification.CONFLICT)
                    .conflictReason("invalid-criteria: bad score")
                    .build();
            revisions.saveAndFlush(conflictRev);

            AttemptGradeRevisionEntity inheritedBaseRev = AttemptGradeRevisionEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptInheritedGlobal)
                    .source("PRACTICAL")
                    .sourceRevision(2)
                    .sourceAuditId("audit-ig-2")
                    .sourceEventId(UUID.randomUUID())
                    .previousQuality(new BigDecimal("50.00"))
                    .quality(new BigDecimal("80.00"))
                    .rectifiedAt(now)
                    .receivedAt(now)
                    .minimumsWaived(false)
                    .requiredMinimumsMet(null)
                    .applicationStatus(AttemptGradeRectification.APPLIED)
                    .build();
            inheritedBaseRev.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                    .criterionId("c1")
                    .kind("CRITERION")
                    .label("Tests")
                    .weight(new BigDecimal("100"))
                    .effectiveWeight(new BigDecimal("100"))
                    .score(new BigDecimal("80"))
                    .contribution(new BigDecimal("80.00"))
                    .minimum(new BigDecimal("50"))
                    .minimumMet(Boolean.TRUE)
                    .notApplicable(false)
                    .source("DETERMINISTIC")
                    .build());
            revisions.saveAndFlush(inheritedBaseRev);

            AttemptGradeRevisionEntity inheritedGlobalRev = AttemptGradeRevisionEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptInheritedGlobal)
                    .source("PRACTICAL")
                    .sourceRevision(3)
                    .sourceAuditId("audit-ig-3")
                    .sourceEventId(UUID.randomUUID())
                    .previousQuality(new BigDecimal("80.00"))
                    .quality(new BigDecimal("85.00"))
                    .rectifiedAt(now.plusSeconds(30))
                    .receivedAt(now.plusSeconds(30))
                    .minimumsWaived(false)
                    .requiredMinimumsMet(null)
                    .applicationStatus(AttemptGradeRectification.APPLIED)
                    .build();
            revisions.saveAndFlush(inheritedGlobalRev);

            AttemptGradeRevisionEntity contraryPendingRev = AttemptGradeRevisionEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptInheritedGlobal)
                    .source("PRACTICAL")
                    .sourceRevision(4)
                    .sourceAuditId("audit-ig-4")
                    .sourceEventId(UUID.randomUUID())
                    .previousQuality(new BigDecimal("85.00"))
                    .quality(new BigDecimal("40.00"))
                    .rectifiedAt(now.plusSeconds(60))
                    .receivedAt(now.plusSeconds(60))
                    .minimumsWaived(false)
                    .requiredMinimumsMet(Boolean.FALSE)
                    .applicationStatus(AttemptGradeRectification.PENDING)
                    .build();
            contraryPendingRev.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                    .criterionId("c1")
                    .kind("CRITERION")
                    .label("Tests")
                    .weight(new BigDecimal("100"))
                    .effectiveWeight(new BigDecimal("100"))
                    .score(new BigDecimal("40"))
                    .contribution(new BigDecimal("40.00"))
                    .minimum(new BigDecimal("50"))
                    .minimumMet(Boolean.FALSE)
                    .notApplicable(false)
                    .source("DETERMINISTIC")
                    .build());
            revisions.saveAndFlush(contraryPendingRev);
            entityManager.clear();
        });

        // Read outside any outer transaction to ensure eager fetching works without OSIV.
        AttemptRectificationSummaryResponse singleSummary = revisionQueries.summary(attemptAppliedWithPending);
        assertThat(singleSummary).isNotNull();
        assertThat(singleSummary.resultRevision()).isEqualTo(2);
        assertThat(singleSummary.sourceRevision()).isEqualTo(2);
        assertThat(singleSummary.sourceQuality()).isEqualByComparingTo("80.00");
        assertThat(singleSummary.status()).isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(singleSummary.requiredMinimumsMet()).isTrue();
        assertThat(singleSummary.criteria()).hasSize(1);
        assertThat(singleSummary.criteria().getFirst().criterionId()).isEqualTo("c1");
        assertThat(singleSummary.criteria().getFirst().contribution()).isEqualByComparingTo("48.00");

        AttemptRectificationSummaryResponse inheritedSummary = revisionQueries.summary(attemptInheritedGlobal);
        assertThat(inheritedSummary).isNotNull();
        assertThat(inheritedSummary.resultRevision()).isEqualTo(3);
        assertThat(inheritedSummary.sourceRevision()).isEqualTo(3);
        assertThat(inheritedSummary.criteria()).isEmpty();
        assertThat(inheritedSummary.status()).isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(inheritedSummary.requiredMinimumsMet()).isTrue();

        Map<UUID, AttemptRectificationSummaryResponse> batch = outcomeViews.rectificationViews(
                List.of(attemptAppliedWithPending, attemptConflictOnly, attemptNoRevisions, attemptInheritedGlobal));
        assertThat(batch).containsOnlyKeys(attemptAppliedWithPending, attemptConflictOnly, attemptInheritedGlobal);
        assertThat(batch.get(attemptAppliedWithPending)).isEqualTo(singleSummary);
        assertThat(batch.get(attemptInheritedGlobal)).isEqualTo(inheritedSummary);

        AttemptRectificationSummaryResponse conflictSummary = batch.get(attemptConflictOnly);
        assertThat(conflictSummary.resultRevision()).isEqualTo(1);
        assertThat(conflictSummary.sourceRevision()).isEqualTo(1);
        assertThat(conflictSummary.sourceQuality()).isNull();
        assertThat(conflictSummary.rectifiedAt()).isNull();
        assertThat(conflictSummary.criteria()).isEmpty();
        assertThat(conflictSummary.status()).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(conflictSummary.requiredMinimumsMet()).isNull();
    }

    private void saveAttempt(UUID attemptId, UUID challengeId, UUID versionId, UUID studentId,
            int attemptNumber, LocalDateTime localNow) {
        attempts.saveAndFlush(AttemptEntity.builder()
                .id(attemptId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(studentId)
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .attemptNumber(attemptNumber)
                .countsTowardBudget(false)
                .createdBy(studentId)
                .startedAt(localNow)
                .createdAt(localNow)
                .build());
    }
}

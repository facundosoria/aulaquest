package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionCriterionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** PostgreSQL persistence and V145 schema validation for grade revision criteria. */
@SpringBootTest(classes = ChallengeWebFixture.class)
class AttemptGradeRevisionCriteriaPostgresTest {
    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(AttemptGradeRevisionCriteriaPostgresTest.class);

    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private AttemptRepository attempts;
    @Autowired private AttemptCriterionScoreRepository originalCriteria;
    @Autowired private AttemptGradeRevisionRepository revisions;
    @Autowired private AttemptGradeRevisionCriterionRepository revisionCriteria;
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
    void persistsAndReloadsRevisionCriteriaAndMinimumsInNewContextWithoutAlteringOriginalCriteria() {
        UUID attemptId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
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
            attempts.saveAndFlush(AttemptEntity.builder()
                    .id(attemptId)
                    .organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .challengeId(challengeId)
                    .challengeVersionId(versionId)
                    .studentId(studentId)
                    .courseId(UUID.randomUUID())
                    .category(ChallengeCategory.NORMAL)
                    .status(AttemptStatus.COMPLETED)
                    .attemptNumber(1)
                    .countsTowardBudget(false)
                    .createdBy(studentId)
                    .startedAt(localNow)
                    .createdAt(localNow)
                    .build());
            originalCriteria.save(AttemptCriterionScoreEntity.builder()
                    .id(UUID.randomUUID())
                    .attemptId(attemptId)
                    .criterionId("c1")
                    .label("Original")
                    .weight(new BigDecimal("100"))
                    .score(new BigDecimal("50.00"))
                    .contribution(new BigDecimal("50.00"))
                    .source(CriterionSource.NON_DETERMINISTIC)
                    .notApplicable(false)
                    .build());

            AttemptGradeRevisionEntity revision = AttemptGradeRevisionEntity.builder()
                    .id(revisionId)
                    .attemptId(attemptId)
                    .source("PRACTICAL")
                    .sourceRevision(2)
                    .sourceAuditId(UUID.randomUUID().toString())
                    .sourceEventId(eventId)
                    .previousQuality(new BigDecimal("50.00"))
                    .quality(new BigDecimal("80.50"))
                    .reason("Rubric update")
                    .performedByUserId("prof-1")
                    .rectifiedAt(now)
                    .receivedAt(now)
                    .minimumsWaived(false)
                    .requiredMinimumsMet(Boolean.TRUE)
                    .applicationStatus("PENDING")
                    .build();
            revision.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                    .criterionId("c1")
                    .kind("CRITERION")
                    .label("Correctness")
                    .weight(new BigDecimal("60"))
                    .effectiveWeight(new BigDecimal("60"))
                    .score(new BigDecimal("80.50"))
                    .contribution(new BigDecimal("48.30"))
                    .minimum(new BigDecimal("50"))
                    .minimumMet(Boolean.TRUE)
                    .notApplicable(false)
                    .source("NON_DETERMINISTIC")
                    .build());
            revision.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                    .criterionId("STYLE")
                    .kind("DIMENSION")
                    .label("Style")
                    .weight(new BigDecimal("40"))
                    .effectiveWeight(new BigDecimal("40"))
                    .score(new BigDecimal("70.00"))
                    .contribution(new BigDecimal("0"))
                    .notApplicable(false)
                    .capped(Boolean.TRUE)
                    .source("DETERMINISTIC")
                    .build());
            revisions.saveAndFlush(revision);
            entityManager.clear();
        });

        transactions.executeWithoutResult(status -> {
            AttemptGradeRevisionEntity reloaded = revisions.findBySourceEventId(eventId).orElseThrow();
            assertThat(reloaded.getRequiredMinimumsMet()).isTrue();
            assertThat(reloaded.isSourceMismatch()).isFalse();
            assertThat(reloaded.getSourceQuality()).isNull();
            assertThat(reloaded.getSourceMinimumsMet()).isNull();
            assertThat(reloaded.getCriteria()).hasSize(2);
            assertThat(reloaded.getCriteria().get(0).getCriterionId()).isEqualTo("STYLE");
            assertThat(reloaded.getCriteria().get(0).getKind()).isEqualTo("DIMENSION");
            assertThat(reloaded.getCriteria().get(0).getCapped()).isTrue();
            assertThat(reloaded.getCriteria().get(1).getCriterionId()).isEqualTo("c1");
            assertThat(reloaded.getCriteria().get(1).getScore()).isEqualByComparingTo("80.50");
            assertThat(reloaded.getCriteria().get(1).getMinimumMet()).isTrue();

            List<AttemptGradeRevisionCriterionEntity> byRepo =
                    revisionCriteria.findByRevisionIdOrderByCriterionIdAsc(revisionId);
            assertThat(byRepo).hasSize(2);

            List<AttemptCriterionScoreEntity> original = originalCriteria.findByAttemptIdOrderByCriterionId(attemptId);
            assertThat(original).hasSize(1);
            assertThat(original.get(0).getScore()).isEqualByComparingTo("50.00");
        });
    }
}

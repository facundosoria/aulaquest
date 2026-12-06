package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * Round trip of the stored experience breakdown against the generated schema.
 *
 * <p>The replacement case is the one that matters: a rectification replaces an existing breakdown in
 * the same transaction, so the delete of the previous rows has to reach the database before the
 * inserts that reuse the same positions.
 */
@SpringBootTest
@Transactional
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:experience-breakdown;MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE")
class AttemptExperienceBreakdownStoreIntegrationTest {

    @Autowired
    private AttemptExperienceBreakdownStore store;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private AttemptCriterionScoreRepository criteria;

    @Test
    void replacesAnExistingBreakdownWithoutCollidingOnTheReusedPositions() {
        UUID attemptId = storedAttempt();

        store.replace(attemptId, breakdown(178));
        store.replace(attemptId, breakdown(201));

        ExperienceBreakdown stored = store.find(attemptId, 201, null).orElseThrow();
        assertThat(stored.total()).isEqualTo(201);
        assertThat(stored.rows()).hasSize(2);
        assertThat(stored.modifiers()).hasSize(1);
        assertThat(stored.rows()).extracting(ExperienceBreakdown.Row::xpAwarded)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("120.60"), new BigDecimal("80.40"));
    }

    @Test
    void readsTheRubricContributionsTheAwardIsSplitAcross() {
        UUID attemptId = storedAttempt();
        criteria.saveAll(List.of(
                criterion(attemptId, "style", "40.00"),
                criterion(attemptId, "correctness", "60.00")));

        assertThat(store.sharesOf(attemptId)).extracting(ExperienceBreakdown.CriterionShare::criterionId)
                .containsExactly("correctness", "style");
    }

    @Test
    void reportsNoBreakdownForAnAttemptWithoutStoredRows() {
        UUID attemptId = storedAttempt();

        assertThat(store.find(attemptId, 0, null)).isEmpty();
        assertThat(store.sharesOf(attemptId)).isEmpty();
    }

    private UUID storedAttempt() {
        UUID attemptId = UUID.randomUUID();
        attempts.save(AttemptEntity.builder()
                .id(attemptId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .challengeId(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .createdBy(UUID.randomUUID())
                .status(AttemptStatus.COMPLETED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .createdAt(LocalDateTime.now())
                .build());
        return attemptId;
    }

    private static ExperienceBreakdown breakdown(int total) {
        return new ExperienceBreakdown(total,
                List.of(new ExperienceBreakdown.Row("criterion-correctness", new BigDecimal("120.60")),
                        new ExperienceBreakdown.Row("criterion-style", new BigDecimal("80.40"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.AI_ADJUSTMENT,
                        new BigDecimal("38"), null, null, -9)));
    }

    private static AttemptCriterionScoreEntity criterion(UUID attemptId, String criterionId, String contribution) {
        return AttemptCriterionScoreEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .criterionId(criterionId)
                .weight(new BigDecimal("50.00"))
                .score(new BigDecimal("80.00"))
                .contribution(new BigDecimal(contribution))
                .createdAt(LocalDateTime.now())
                .build();
    }
}

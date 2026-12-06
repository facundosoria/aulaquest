package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceRowEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceModifierRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceRowRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AttemptExperienceBreakdownStoreTest {

    private static final UUID ATTEMPT = UUID.randomUUID();

    private final AttemptCriterionScoreRepository criteria = mock(AttemptCriterionScoreRepository.class);
    private final AttemptExperienceRowRepository rows = mock(AttemptExperienceRowRepository.class);
    private final AttemptExperienceModifierRepository modifiers =
            mock(AttemptExperienceModifierRepository.class);

    private final AttemptExperienceBreakdownStore store = new AttemptExperienceBreakdownStore(
            criteria, rows, modifiers);

    @Test
    void readsTheRubricContributionsInCriterionOrder() {
        when(criteria.findByAttemptIdOrderByCriterionId(ATTEMPT)).thenReturn(List.of(
                criterion("correctness", "68.88"),
                criterion("style", "6.88")));

        assertThat(store.sharesOf(ATTEMPT)).extracting(ExperienceBreakdown.CriterionShare::criterionId)
                .containsExactly("correctness", "style");
        assertThat(store.sharesOf(ATTEMPT).getFirst().contribution()).isEqualByComparingTo("68.88");
    }

    @Test
    void reportsNoSharesWhenTheCorrectionHasNoRubric() {
        when(criteria.findByAttemptIdOrderByCriterionId(ATTEMPT)).thenReturn(List.of());

        assertThat(store.sharesOf(ATTEMPT)).isEmpty();
    }

    @Test
    void replacesTheStoredBreakdownClearingThePreviousOne() {
        store.replace(ATTEMPT, new ExperienceBreakdown(169,
                List.of(new ExperienceBreakdown.Row("base", new BigDecimal("178.00"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.AI_ADJUSTMENT,
                        new BigDecimal("38"), null, null, -9))));

        verify(rows).deleteByAttemptId(ATTEMPT);
        verify(modifiers).deleteByAttemptId(ATTEMPT);
        verify(rows).saveAll(anyList());
        verify(modifiers).saveAll(anyList());
    }

    @Test
    void onlyClearsTheStoredBreakdownWhenNothingIsAwarded() {
        store.replace(ATTEMPT, null);

        verify(rows).deleteByAttemptId(ATTEMPT);
        verify(modifiers).deleteByAttemptId(ATTEMPT);
    }

    @Test
    void readsTheStoredBreakdownWithTheAwardedTotal() {
        when(rows.findByAttemptIdOrderByPosition(ATTEMPT)).thenReturn(List.of(
                storedRow("criterion-correctness", "148.36", 0),
                storedRow("criterion-style", "14.82", 1)));
        when(modifiers.findByAttemptIdOrderByPosition(ATTEMPT)).thenReturn(List.of(storedModifier()));

        ExperienceBreakdown breakdown = store.find(ATTEMPT, 169, null).orElseThrow();

        assertThat(breakdown.total()).isEqualTo(169);
        assertThat(breakdown.rows()).extracting(ExperienceBreakdown.Row::rowId)
                .containsExactly("criterion-correctness", "criterion-style");
        assertThat(breakdown.modifiers()).singleElement().satisfies(modifier ->
                assertThat(modifier.bonusXp()).isEqualTo(-9));
    }

    @Test
    void reportsNoBreakdownForAnAttemptClosedBeforeItWasRecorded() {
        when(rows.findByAttemptIdOrderByPosition(ATTEMPT)).thenReturn(List.of());

        assertThat(store.find(ATTEMPT, 202, null)).isEmpty();
    }

    private static AttemptCriterionScoreEntity criterion(String criterionId, String contribution) {
        return AttemptCriterionScoreEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT)
                .criterionId(criterionId)
                .weight(new BigDecimal("50.00"))
                .score(new BigDecimal("80.00"))
                .contribution(new BigDecimal(contribution))
                .build();
    }

    private static AttemptExperienceRowEntity storedRow(String rowId, String xp, int position) {
        return AttemptExperienceRowEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT)
                .rowId(rowId)
                .xpAwarded(new BigDecimal(xp))
                .position(position)
                .build();
    }

    private static AttemptExperienceModifierEntity storedModifier() {
        return AttemptExperienceModifierEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT)
                .type(ExperienceBreakdown.AI_ADJUSTMENT)
                .aiUsageScore(new BigDecimal("38"))
                .bonusXp(-9)
                .position(0)
                .build();
    }
}

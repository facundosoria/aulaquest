package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssistantBudgetReaderTest {

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AssistantStepStore store = mock(AssistantStepStore.class);
    private final AssistantBudgetReader reader = new AssistantBudgetReader(attempts, store);

    private static AttemptEntity attempt(Integer turns) {
        return AttemptEntity.builder().id("a-1").assistantMaxTurns(turns).build();
    }

    @Test
    void anAttemptWithoutBudgetIsNotReadAtAll() {
        assertThat(reader.of(attempt(null))).isEmpty();
        verifyNoInteractions(store);
    }

    @Test
    void aTurnLimitReportsTurnsAndTheStepMetric() {
        when(store.budgetUsage("a-1")).thenReturn(new AssistantStepStore.BudgetUsage(12, 3, 0));

        assertThat(reader.of(attempt(4))).contains(new AiBudget(3, 4, 12));
    }

    @Test
    void theUsageViewIsPresentForAnAttemptWithStepsEvenWithoutBudget() {
        when(attempts.findById("a-1")).thenReturn(Optional.of(attempt(null)));
        when(store.budgetUsage("a-1")).thenReturn(new AssistantStepStore.BudgetUsage(4, 2, 0));

        assertThat(reader.usage("a-1", 9)).contains(new AiBudget(2, null, 4));
    }

    @Test
    void theUsageViewIsAbsentWithoutBudgetAndWithoutSteps() {
        when(attempts.findById("a-1")).thenReturn(Optional.of(attempt(null)));
        when(store.budgetUsage("a-1")).thenReturn(new AssistantStepStore.BudgetUsage(0, 0, 0));

        assertThat(reader.usage("a-1", 0)).isEmpty();
    }

    @Test
    void anAttemptWithABudgetButNoStepsReportsZeros() {
        when(attempts.findById("a-1")).thenReturn(Optional.of(attempt(5)));
        when(store.budgetUsage("a-1")).thenReturn(new AssistantStepStore.BudgetUsage(0, 0, 0));

        assertThat(reader.usage("a-1", 0)).contains(new AiBudget(0, 5, 0));
    }

    @Test
    void stepsWrittenBeforeTheTurnMarkTakeTheTurnsFromTheEvidence() {
        when(attempts.findById("a-1")).thenReturn(Optional.of(attempt(null)));
        when(store.budgetUsage("a-1")).thenReturn(new AssistantStepStore.BudgetUsage(22, 0, 22));

        assertThat(reader.usage("a-1", 8)).contains(new AiBudget(8, null, 22));
    }
}

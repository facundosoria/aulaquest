package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Reads how much of its assistant usage budget an attempt has used. The limits are the ones frozen in the attempt
 * when it opened; the counters come from the stored steps.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@RequiredArgsConstructor
public class AssistantBudgetReader {

    /** Attempts, for the frozen limits. */
    private final AttemptJpaRepository attempts;

    /** Steps, for the counters. */
    private final AssistantStepStore store;

    /**
     * Tells whether the attempt has any budget.
     * @param attempt the attempt
     * @return true when it froze a turn limit
     */
    public static boolean hasBudget(AttemptEntity attempt) {
        return attempt.getAssistantMaxTurns() != null;
    }

    /**
     * Reads the budget of an attempt that has one.
     * @param attempt the attempt
     * @return the counters, empty when the attempt has no budget at all
     */
    public Optional<AiBudget> of(AttemptEntity attempt) {
        if (!hasBudget(attempt)) {
            return Optional.empty();
        }
        AssistantStepStore.BudgetUsage usage = store.budgetUsage(attempt.getId());
        return Optional.of(new AiBudget(usage.turns(), attempt.getAssistantMaxTurns(), usage.steps()));
    }

    /**
     * Reads the budget for the teacher's usage view: present when the attempt has a budget or ran any step.
     * @param attemptId the attempt
     * @param evidenceTurns turns the evidence shows, used when steps were stored before the turn mark existed
     * @return the counters, empty when the attempt has no budget and no step
     */
    public Optional<AiBudget> usage(String attemptId, int evidenceTurns) {
        AssistantStepStore.BudgetUsage usage = store.budgetUsage(attemptId);
        Optional<AttemptEntity> attempt = attempts.findById(attemptId);
        Integer maxTurns = attempt.map(AttemptEntity::getAssistantMaxTurns).orElse(null);
        if (usage.steps() == 0 && maxTurns == null) {
            return Optional.empty();
        }
        int turns = usage.unmarkedSteps() > 0 ? evidenceTurns : usage.turns();
        return Optional.of(new AiBudget(turns, maxTurns, usage.steps()));
    }
}

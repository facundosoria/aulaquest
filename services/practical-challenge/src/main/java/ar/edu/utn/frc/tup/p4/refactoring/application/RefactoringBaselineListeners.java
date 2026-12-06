package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Reacts once a save or a request is committed: a saved template requests a
 * baseline and a requested run is started.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefactoringBaselineListeners {

    /** Owns the runs against the starter. */
    private final RefactoringBaselineService service;

    /**
     * Requests a baseline for the new commits of a saved template.
     * @param event the saved template
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTemplateCommitted(TemplateCommittedEvent event) {
        try {
            service.requestFor(event.challengeId());
        } catch (RuntimeException failure) {
            log.warn("No refactoring baseline could be requested for challenge {}", event.challengeId(), failure);
        }
    }

    /**
     * Revalidates the baseline after the rubric of a refactoring challenge changes.
     * @param event the challenge whose rubric changed
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRubricChanged(RefactoringRubricChangedEvent event) {
        try {
            service.requestFor(event.challengeId());
        } catch (RuntimeException failure) {
            log.warn("No refactoring baseline could be requested after the rubric of challenge {} changed",
                    event.challengeId(), failure);
        }
    }

    /**
     * Starts a requested baseline.
     * @param event the requested run
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(RefactoringBaselineRequested event) {
        try {
            service.dispatch(event.baselineId());
        } catch (RuntimeException failure) {
            log.warn("The refactoring baseline {} could not be started", event.baselineId(), failure);
        }
    }
}

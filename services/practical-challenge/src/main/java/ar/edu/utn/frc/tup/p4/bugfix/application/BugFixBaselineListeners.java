package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Reacts once a save or a request is committed: a saved template requests a
 * run against the original code, and a requested run is started. Neither
 * throws, so a failure here never reaches the professor's save.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BugFixBaselineListeners {

    /** Owns the runs against the original code. */
    private final BugFixBaselineService service;

    /**
     * Requests a run for the new commits of a saved template.
     * @param event the saved template
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTemplateCommitted(TemplateCommittedEvent event) {
        try {
            service.requestFor(event.challengeId());
        } catch (RuntimeException failure) {
            log.warn("No run of the original code could be requested for challenge {}", event.challengeId(), failure);
        }
    }

    /**
     * Starts a requested run.
     * @param event the requested run
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(BugFixBaselineRequested event) {
        try {
            service.dispatch(event.baselineId());
        } catch (RuntimeException failure) {
            log.warn("The run {} of the original code could not be started", event.baselineId(), failure);
        }
    }
}

package ar.edu.utn.frc.tup.p4.bugfix.application;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Dispatches editor previews after their snapshot transaction commits. */
@Component
@Slf4j
@RequiredArgsConstructor
public class BugFixPreviewListeners {

    /** Owns preview lifecycle and persistence. */
    private final BugFixPreviewService service;

    /**
     * Dispatches a preview after its request commits.
     * @param event configured event
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(BugFixPreviewRequested event) {
        try {
            service.dispatch(event.previewId());
        } catch (RuntimeException failure) {
            log.warn("Bug-fix preview {} could not be started", event.previewId(), failure);
        }
    }
}

package ar.edu.utn.frc.tup.p4.refactoring.application;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Reacts once a preview request is committed: the preview is started. A
 * failure here never reaches the professor's request.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefactoringPreviewListeners {

    /** Owns the editor previews. */
    private final RefactoringPreviewService service;

    /**
     * Starts a requested preview.
     * @param event the requested preview
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(RefactoringPreviewRequested event) {
        try {
            service.dispatch(event.previewId());
        } catch (RuntimeException failure) {
            log.warn("The refactoring preview {} could not be started", event.previewId(), failure);
        }
    }
}

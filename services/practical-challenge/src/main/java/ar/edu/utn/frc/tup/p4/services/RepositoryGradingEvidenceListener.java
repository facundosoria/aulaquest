package ar.edu.utn.frc.tup.p4.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Prepares inference once sandbox evidence commits; the job recovers misses. */
@Component
@RequiredArgsConstructor
@Slf4j
public class RepositoryGradingEvidenceListener {

    /** Transactional preparation boundary. */
    private final RepositoryGradingRouteTrigger trigger;

    /**
     * A failed handoff must not fail an already committed sandbox result.
     * @param event committed sandbox evidence
     */
    @TransactionalEventListener
    public void onEvidence(RepositoryGradingRouteTrigger.EvidenceReady event) {
        try {
            trigger.afterInternalCorrection(event.sandboxExecutionId());
        } catch (RuntimeException failure) {
            log.warn("Grading preparation deferred for sandbox run {} ({})", event.sandboxExecutionId(),
                    failure.getClass().getSimpleName());
        }
    }
}

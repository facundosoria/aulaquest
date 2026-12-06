package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService;

import lombok.extern.slf4j.Slf4j;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Asks for the AI usage profile of a just-closed attempt.
 */
@Slf4j
final class ClosedAttemptProfileRecorder {

    /** Calculates and saves the profile on closure. */
    private final AiUsageProfileService profiles;

    /**
     * Creates the recorder.
     * @param profileService the profile service
     */
    ClosedAttemptProfileRecorder(AiUsageProfileService profileService) {
        this.profiles = profileService;
    }

    /**
     * Requests the profile once the closure transaction is committed (and the
     * attempt is released); a profile failure cannot break the closure.
     * @param attemptId the closed attempt
     */
    void afterCommit(String attemptId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            record(attemptId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                record(attemptId);
            }
        });
    }

    private void record(String attemptId) {
        try {
            profiles.recordAtClose(attemptId);
        } catch (RuntimeException failure) {
            log.warn("AI usage profile of attempt {} could not be recorded at close: {}", attemptId,
                    failure.getClass().getSimpleName());
        }
    }
}

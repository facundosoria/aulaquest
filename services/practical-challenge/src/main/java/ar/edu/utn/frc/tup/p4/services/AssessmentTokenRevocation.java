package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenRevokerPort;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Best-effort revocation of the Users assessment token of a frozen attempt.
 */
@Slf4j
final class AssessmentTokenRevocation {

    /** Times the revocation is tried before the failure is reported. */
    private static final int REVOKE_ATTEMPTS = 3;

    /** Pause between two attempts: long enough for a restarting Users service. */
    private static final long REVOKE_RETRY_PAUSE_MILLIS = 250L;

    /** Revocation boundary; null where it is not wired. */
    private final ObjectProvider<AssessmentAccessTokenRevokerPort> revoker;

    /**
     * Creates the collaborator.
     * @param tokenRevoker Users assessment token revocation boundary, or null
     */
    AssessmentTokenRevocation(ObjectProvider<AssessmentAccessTokenRevokerPort> tokenRevoker) {
        this.revoker = tokenRevoker;
    }

    /**
     * Revokes the Users credential once the surrounding transaction has committed.
     * The revocation is a remote delete that cannot be rolled back, so doing it
     * before the commit could leave an open attempt without its credential.
     * Without an active transaction it is revoked at once.
     * @param attemptId the frozen attempt
     */
    void afterCommit(String attemptId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            revoke(attemptId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                revoke(attemptId);
            }
        });
    }

    /**
     * Revokes the Users credential after a submitted attempt freezes.
     * A remote failure must not prevent submission.
     * @param attemptId the frozen attempt
     */
    private void revoke(String attemptId) {
        if (revoker == null) {
            return;
        }
        AssessmentAccessTokenRevokerPort tokenRevoker = revoker.getIfAvailable();
        if (tokenRevoker == null) {
            return;
        }
        for (int attempt = 1; attempt <= REVOKE_ATTEMPTS; attempt++) {
            try {
                tokenRevoker.revoke(attemptId);
                return;
            } catch (RuntimeException failure) {
                if (attempt == REVOKE_ATTEMPTS) {
                    // The credential keeps its expiry, so the attempt is not
                    // blocked; the operator can find tokens still valid.
                    log.error("ASSESSMENT_TOKEN_REVOKE_FAILED attemptId={} attempts={}", attemptId, attempt, failure);
                } else {
                    log.warn("Failed to revoke the Users assessment token for attempt {} (attempt {} of {})",
                            attemptId, attempt, REVOKE_ATTEMPTS, failure);
                    pauseBeforeRetry();
                }
            }
        }
    }

    private static void pauseBeforeRetry() {
        try {
            Thread.sleep(REVOKE_RETRY_PAUSE_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}

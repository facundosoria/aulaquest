package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;

/** Drains bounded pages of persisted asynchronous practical openings. */
@Service
public class PracticalProvisioningSweep {
    /** Per-attempt failure diagnostics. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalProvisioningSweep.class);
    /** Persisted pending attempts. */
    private final AttemptRepository attempts;
    /** Continuation with short transactional checkpoints. */
    private final PracticalProvisioningContinuation continuation;
    /** Maximum page size. */
    private final int batchSize;
    /** Last attempt handled in this cycle; the cycle restarts after the last page. */
    private UUID cursor;
    /** Separate cursor keeps failed technical aborts from blocking later retries. */
    private UUID abortCursor;

    /** Creates the bounded provisioning sweep.
     * @param repository attempt persistence
     * @param provisioningContinuation asynchronous continuation
     * @param settings batch settings
     */
    public PracticalProvisioningSweep(AttemptRepository repository,
            PracticalProvisioningContinuation provisioningContinuation, AsyncProvisioningProperties settings) {
        attempts = repository;
        continuation = provisioningContinuation;
        batchSize = settings.batchSize();
    }

    /** Continues one page even when the feature flag for new openings is off. */
    public void reconcile() {
        Slice<AttemptEntity> candidates = attempts.findAsyncProvisioningCandidates(
                cursor, PageRequest.of(0, batchSize));
        for (AttemptEntity attempt : candidates) {
            try {
                continuation.reconcile(attempt.getId());
            } catch (RuntimeException failure) {
                LOGGER.warn("PRACTICAL_PROVISIONING_RETRY_FAILED attemptId={}", attempt.getId(), failure);
            }
        }
        // A keyset cursor cannot skip rows when the set shrinks under it, and
        // restarting at the end keeps a failing row from starving the backlog.
        cursor = nextCursor(candidates);
        retryPendingAborts();
    }

    private void retryPendingAborts() {
        var page = attempts.findPendingPracticalAborts(abortCursor, PageRequest.of(0, batchSize));
        for (UUID attemptId : page) {
            try {
                continuation.retryAbort(attemptId);
            } catch (RuntimeException failure) {
                LOGGER.warn("PRACTICAL_ABORT_RETRY_FAILED attemptId={}", attemptId, failure);
            }
        }
        abortCursor = nextAbortCursor(page);
    }

    // A short page ends the scan, so the next sweep restarts from the beginning.
    private UUID nextAbortCursor(List<UUID> page) {
        return page.size() == batchSize ? page.getLast() : null;
    }

    private static UUID nextCursor(Slice<AttemptEntity> candidates) {
        return candidates.hasNext() ? candidates.getContent().getLast().getId() : null;
    }
}

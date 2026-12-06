package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Recovers only absent requests; never freezes or republishes an attempt. */
@Service
@RequiredArgsConstructor
public class AttemptClosedRecoveryService {
    /** Limits a recovery waiting on a busy attempt or database. */
    private static final int TRANSACTION_TIMEOUT_SECONDS = 30;
    /** Shared lock with submission and tutor execution. */
    private final AttemptJpaRepository attempts;
    /** Existing immutable outbox writer and identity check. */
    private final AttemptClosedOutboxService outbox;

    /**
     * Commits one recovery independently of other failed attempts.
     * @param attemptId discovered candidate
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = TRANSACTION_TIMEOUT_SECONDS)
    public void recover(String attemptId) {
        attempts.findByIdForUpdate(attemptId)
                .filter(attempt -> attempt.getSubmissionDatetime() != null)
                .ifPresent(outbox::enqueue);
    }
}

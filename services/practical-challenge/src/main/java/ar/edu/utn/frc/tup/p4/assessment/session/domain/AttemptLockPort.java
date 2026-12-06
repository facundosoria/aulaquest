package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.Optional;

/**
 * Hot-path port of the per-attempt lock (U25): an operation that steps the state of
 * an attempt (issuing a code, opening its session) takes this lock first, so two
 * callers of the same attempt are serialized. The first implementation runs in
 * process and delegates to the pessimistic row lock of the store; a shared store is
 * introduced only when a second replica exists. The lock state is not evidence and is
 * never cached.
 */
@SuppressWarnings("PMD.CommentSize")
public interface AttemptLockPort {

    /**
     * Finds an attempt while holding a write lock on its row until the end of the
     * transaction, so a check-and-change transition is atomic across concurrent
     * callers.
     * @param attemptId the attempt
     * @return the locked attempt, or empty when it does not exist
     */
    Optional<AttemptEntity> lockForUpdate(String attemptId);
}

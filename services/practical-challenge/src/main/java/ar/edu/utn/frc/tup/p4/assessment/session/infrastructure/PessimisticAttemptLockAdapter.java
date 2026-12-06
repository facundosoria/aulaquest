package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptLockPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * First, in-process adapter of {@link AttemptLockPort} (U25): it takes the
 * pessimistic row lock of the attempt in the current transaction, so two callers of
 * the same attempt are serialized in the store. It is the default implementation; a
 * shared store would replace it without changing its consumers.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class PessimisticAttemptLockAdapter implements AttemptLockPort {

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /**
     * Creates the adapter.
     * @param attemptRepository attempts of the students
     */
    public PessimisticAttemptLockAdapter(AttemptJpaRepository attemptRepository) {
        this.attempts = attemptRepository;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<AttemptEntity> lockForUpdate(String attemptId) {
        return attempts.findByIdForUpdate(attemptId);
    }
}

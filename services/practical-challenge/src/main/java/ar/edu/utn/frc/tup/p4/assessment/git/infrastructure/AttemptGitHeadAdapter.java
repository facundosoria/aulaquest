package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitHeadPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.PktLineRefUpdateParser;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Reconciles the attempt head from an accepted push (GIT-009). The delivery branch
 * is {@code main} (U22, GIT-014): a push that moves it updates {@code head_sha} to
 * the new sha without a webhook. A deleted branch never sets a head.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptGitHeadAdapter implements GitHeadPort {

    /** Delivery branch of the attempt repository (U22). */
    private static final String DELIVERY_REF = "refs/heads/main";

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /**
     * Creates the adapter.
     * @param attemptRepository attempts of the students
     */
    public AttemptGitHeadAdapter(AttemptJpaRepository attemptRepository) {
        this.attempts = attemptRepository;
    }

    /**
     * {@inheritDoc}
     * The attempt row is read with the same pessimistic lock the freeze takes, so this write waits for a freeze in
     * flight and starts from the submission it recorded instead of overwriting it with a stale copy of the row.
     */
    @Override
    @Transactional
    public void reconcileHead(String attemptId, List<RefUpdate> updates) {
        Optional<RefUpdate> delivery = updates.stream()
                .filter(update -> DELIVERY_REF.equals(update.refName()))
                .filter(update -> !PktLineRefUpdateParser.ZERO_SHA.equals(update.newSha()))
                .findFirst();
        if (delivery.isEmpty()) {
            return;
        }
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null) {
            return;
        }
        attempt.recordNewHead(delivery.get().newSha());
        attempts.save(attempt);
    }
}

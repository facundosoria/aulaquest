package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRetentionProperties;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Internal lifecycle boundary and bounded cleanup; no inference completion is treated as definitive correction. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingRetentionService {

    /** Shares inference row ownership/locking with dispatch and callbacks. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Configurable retention and bounded database work. */
    private final GradingRetentionProperties properties;
    /** Trusted server clock. */
    private final Clock clock;

    /**
     * Must participate in the authoritative correction/review transaction; never exposed as a student endpoint.
     * Reopening clears finality and sets a hold; closing review must supply the new definitive correction time.
     * No production lifecycle caller is enabled until atomic correction publication is implemented.
     * @param id original inference identity
     * @param finalizedAt definitive correction time, or null for pending/reopened work
     * @param hold explicit open-review/appeal hold
     * @return false when copies were already erased; never restore them or block later academic review
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean recordCorrectionBoundary(UUID id, Instant finalizedAt, boolean hold) {
        return inferences.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException("The inference reservation is unavailable"))
                .recordRetentionBoundary(finalizedAt, hold, clock.instant());
    }

    /**
     * Erases at most one configured batch, preserving identity, hashes, state and academic records.
     * A concurrent hold/finality change is rechecked by the atomic update before any payload is removed.
     * @return number of newly erased private payloads
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int eraseExpiredBatch() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(properties.days(), ChronoUnit.DAYS);
        var candidates = inferences.findRetentionCandidates(cutoff, PageRequest.of(0, properties.batchSize()));
        int erased = 0;
        for (UUID id : candidates) {
            erased += inferences.eraseRetainedPayload(id, cutoff, now);
        }
        return erased;
    }
}

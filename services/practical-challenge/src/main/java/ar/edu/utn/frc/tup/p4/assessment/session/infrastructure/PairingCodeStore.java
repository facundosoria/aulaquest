package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Keeps the pairing codes: hashes them and enforces one live code per attempt. The
 * plain code only passes through here, it is never stored.
 *
 * <p>Issuing takes part in the transaction of its caller, which holds the lock of
 * the attempt; consuming runs in its own.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class PairingCodeStore {

    /** Rows the conditional update changes when this call consumes the code. */
    private static final int ROWS_CONSUMED = 1;

    /** Persistence of the codes. */
    private final PairingCodeJpaRepository codes;

    /** Keyed hash the codes are stored with. */
    private final PairingCodeHasher hasher;

    /**
     * Creates the store.
     * @param codeRepository persistence of the codes
     * @param codeHasher keyed hash the codes are stored with
     */
    public PairingCodeStore(PairingCodeJpaRepository codeRepository, PairingCodeHasher codeHasher) {
        this.codes = codeRepository;
        this.hasher = codeHasher;
    }

    /**
     * Counts the codes issued for an attempt since a moment.
     * @param attemptId the attempt
     * @param since lower bound of the creation time
     * @return how many codes were issued
     */
    public long countIssuedSince(String attemptId, Instant since) {
        return codes.countByAttemptIdAndCreatedAtAfter(attemptId, since);
    }

    /**
     * Finds when the oldest code issued for an attempt since a moment was created.
     * @param attemptId the attempt
     * @param since lower bound of the creation time
     * @return its creation time, when there is one
     */
    public Optional<Instant> oldestIssuedSince(String attemptId, Instant since) {
        return codes.findFirstByAttemptIdAndCreatedAtAfterOrderByCreatedAtAsc(attemptId, since)
                .map(PairingCodeEntity::getCreatedAt);
    }

    /**
     * Stores a new code as the only live one of its attempt: the previous live code
     * is invalidated in the same transaction. It must run inside the transaction that
     * holds the lock of the attempt, which is what keeps two requests from racing for
     * the live code.
     * @param attemptId the attempt the code opens
     * @param studentId the student the code is issued to
     * @param normalizedCode the 8 symbols of the code
     * @param now the issue moment
     * @param expiresAt the moment the code stops being valid
     * @return true when stored, false when another code already has the same hash and
     *         the caller must draw a different one
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean storeReplacingLive(String attemptId, String studentId, String normalizedCode, Instant now,
            Instant expiresAt) {
        String codeHash = hasher.hash(normalizedCode);
        if (codes.existsByCodeHash(codeHash)) {
            return false;
        }
        codes.invalidateLive(attemptId, now);
        codes.saveAndFlush(PairingCodeEntity.builder()
                .attemptId(attemptId)
                .studentId(studentId)
                .codeHash(codeHash)
                .createdAt(now)
                .expiresAt(expiresAt)
                .liveAttemptId(attemptId)
                .build());
        return true;
    }

    /**
     * Consumes a code if it is still unused, not replaced and not expired. The
     * check and the mark are one conditional update, so of two parallel calls only
     * one can win. The code is read again after the update, so the returned state
     * is the stored one.
     * @param normalizedCode the 8 symbols of the code
     * @param now the consumption moment
     * @return the code consumed, or empty when it is unknown, used, replaced or expired
     */
    @Transactional
    public Optional<PairingCodeEntity> consume(String normalizedCode, Instant now) {
        String codeHash = hasher.hash(normalizedCode);
        if (codes.consume(codeHash, now) != ROWS_CONSUMED) {
            return Optional.empty();
        }
        return codes.findByCodeHash(codeHash);
    }

    /**
     * Invalidates every live code of an attempt, used by the technical abort so no
     * new session can be opened from a code issued before the abort.
     * @param attemptId the attempt
     * @param now the invalidation moment
     * @return how many live codes were invalidated
     */
    @Transactional
    public int invalidateLive(String attemptId, Instant now) {
        return codes.invalidateLive(attemptId, now);
    }

    /**
     * Tells whether a code could still be consumed right now, without consuming it: it is
     * known, unused, not replaced and not expired. It is a plain read, so it never changes the
     * state of the code.
     * @param normalizedCode the 8 symbols of the code
     * @param now the moment to judge by
     * @return true when {@link #consume} would succeed at that moment
     */
    @Transactional(readOnly = true)
    public boolean isLive(String normalizedCode, Instant now) {
        return codes.findByCodeHash(hasher.hash(normalizedCode))
                .map(code -> code.getConsumedAt() == null && code.getInvalidatedAt() == null
                        && code.getExpiresAt().isAfter(now))
                .orElse(false);
    }
}

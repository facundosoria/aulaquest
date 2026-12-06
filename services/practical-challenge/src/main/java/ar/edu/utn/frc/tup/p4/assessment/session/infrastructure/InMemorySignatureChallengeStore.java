package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsumedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SignatureChallengePort;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * In-process adapter of {@link SignatureChallengePort} (U25, CON-209). It keeps the
 * device proof challenges in memory, single use and short lived, so a challenge issued
 * by one instance is unknown to any other: it serves a single instance (the dev profile
 * on H2), and {@link JdbcSignatureChallengeStore} replaces it wherever the shared state
 * is on ({@link SharedSessionState}). The memory is bounded: once the cap is reached the
 * oldest challenges are dropped, and a consumed or expired challenge is never accepted
 * again.
 */
@Component
@ConditionalOnExpression(SharedSessionState.DISABLED)
@SuppressWarnings("PMD.CommentSize")
public class InMemorySignatureChallengeStore implements SignatureChallengePort {

    /** Challenges kept at most; the oldest are dropped beyond it. */
    static final int DEFAULT_MAX_CHALLENGES = 10_000;

    /** Challenges issued and not yet consumed. */
    private final Map<String, ConsumedSignatureChallenge> challenges = new ConcurrentHashMap<>();

    /** Order the challenges were issued in, to drop the oldest under pressure. */
    private final Queue<String> issuedOrder = new ConcurrentLinkedQueue<>();

    /** Challenges kept at most. */
    private final int maxChallenges;

    /**
     * Creates the store with the default bound.
     */
    public InMemorySignatureChallengeStore() {
        this(DEFAULT_MAX_CHALLENGES);
    }

    /**
     * Creates the store with an explicit bound, so tests can drive the eviction.
     * @param limit challenges kept at most, greater than zero
     */
    InMemorySignatureChallengeStore(int limit) {
        this.maxChallenges = limit;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IssuedSignatureChallenge issue(String sessionId, String attemptId, Instant now, Duration ttl) {
        dropOldestWhileFull();
        String challengeId = UUID.randomUUID().toString();
        String challenge = SignatureChallengeValues.newValue();
        ConsumedSignatureChallenge stored = new ConsumedSignatureChallenge(challengeId, sessionId, attemptId,
                challenge, now.plus(ttl));
        challenges.put(challengeId, stored);
        issuedOrder.add(challengeId);
        return new IssuedSignatureChallenge(challengeId, challenge, stored.expiresAt());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<ConsumedSignatureChallenge> consume(String challengeId, Instant now) {
        if (challengeId == null || challengeId.isBlank()) {
            return Optional.empty();
        }
        ConsumedSignatureChallenge removed = challenges.remove(challengeId);
        if (removed == null || !now.isBefore(removed.expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(removed);
    }

    private void dropOldestWhileFull() {
        while (challenges.size() >= maxChallenges) {
            String oldest = issuedOrder.poll();
            if (oldest == null) {
                return;
            }
            challenges.remove(oldest);
        }
    }
}

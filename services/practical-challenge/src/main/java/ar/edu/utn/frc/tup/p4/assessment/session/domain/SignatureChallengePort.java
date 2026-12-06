package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Hot-path port of the device proof challenges (U25, CON-209). The challenge is
 * single use, bound to the session and the attempt, and short lived. One adapter
 * runs in process for a single instance; the other keeps the challenges in a
 * shared table, so every replica can consume what another issued (S3-HU16).
 * Challenges are ephemeral state, not evidence: a stored one is deleted once
 * consumed or expired, and never reaches the event store.
 */
public interface SignatureChallengePort {

    /**
     * Issues a fresh challenge bound to a session and an attempt.
     * @param sessionId session the challenge is bound to
     * @param attemptId attempt the challenge is bound to
     * @param now the issue moment
     * @param ttl how long the challenge stays valid
     * @return the challenge handed to the app
     */
    IssuedSignatureChallenge issue(String sessionId, String attemptId, Instant now, Duration ttl);

    /**
     * Consumes a challenge if it is still present and not expired. Consume-once is
     * atomic, so of two parallel calls only one can win.
     * @param challengeId the challenge identifier presented by the app
     * @param now the consumption moment
     * @return the challenge consumed, or empty when it is unknown, used or expired
     */
    Optional<ConsumedSignatureChallenge> consume(String challengeId, Instant now);
}

package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.time.Instant;

/**
 * A device proof challenge that a caller consumed (CON-209). It carries the session
 * and attempt it was bound to, so the proof can be verified against the key
 * registered at pairing and nothing is accepted for another session.
 * @param challengeId opaque identifier of the challenge
 * @param sessionId session the challenge was issued to
 * @param attemptId attempt the challenge was issued for
 * @param challenge random value the app signed
 * @param expiresAt moment the challenge stopped being valid
 */
@SuppressWarnings("PMD.CommentSize")
public record ConsumedSignatureChallenge(String challengeId, String sessionId, String attemptId,
        String challenge, Instant expiresAt) {
}

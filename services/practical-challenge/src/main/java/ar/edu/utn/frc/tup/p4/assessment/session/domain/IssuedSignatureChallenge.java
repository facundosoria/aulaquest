package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.time.Instant;

/**
 * A device proof challenge handed to the app (CON-209). The value is a fresh random
 * string the app signs with the device key it registered at pairing; only its
 * identifier and expiry are meaningful to the client.
 * @param challengeId opaque identifier of the challenge
 * @param challenge random value the app must sign
 * @param expiresAt moment the challenge stops being valid
 */
@SuppressWarnings("PMD.CommentSize")
public record IssuedSignatureChallenge(String challengeId, String challenge, Instant expiresAt) {
}

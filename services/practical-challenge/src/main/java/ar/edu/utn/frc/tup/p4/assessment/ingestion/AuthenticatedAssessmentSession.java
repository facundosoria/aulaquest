package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.util.UUID;

/**
 * Session identity established by the session-token authentication boundary.
 *
 * @param sessionId authenticated assessment session id
 * @param deviceKeyId key identifier registered to the session
 * @param devicePublicKeyBase64 canonical SPKI DER Ed25519 public key, in Base64
 */
public record AuthenticatedAssessmentSession(
        UUID sessionId,
        String deviceKeyId,
        String devicePublicKeyBase64
) {
}

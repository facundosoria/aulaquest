package ar.edu.utn.frc.tup.p4.assessment.git.application;

import java.time.Instant;
import java.util.UUID;
import java.util.Set;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;

/**
 * The gateway-validated Git identity and device proof, before they are checked.
 *
 * @param attemptId the attempt id propagated by the gateway
 * @param scopes assessment scopes propagated by the gateway
 * @param challengeId the device proof challenge identifier, may be null
 * @param installId the app installation identifier, may be null
 * @param deviceProof the device proof signature, may be null
 * @param pathSessionId the session named by the request path
 * @param now the moment of the request
 */
@SuppressWarnings("PMD.CommentSize")
public record GitAuthAttempt(String attemptId, Set<SessionScope> scopes,
        String challengeId, String installId, String deviceProof, UUID pathSessionId, Instant now) {
}

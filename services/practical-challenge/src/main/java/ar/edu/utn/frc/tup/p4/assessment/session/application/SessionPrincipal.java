package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;

import java.util.Set;
import java.util.UUID;

/**
 * Who a session token identifies, once it has been checked. Container-facing routes
 * take the attempt and the student from here and never from the request, so a caller
 * cannot name an attempt that is not its own.
 *
 * @param sessionId the session of the token
 * @param attemptId the attempt the session operates on
 * @param studentId the student the session belongs to
 * @param deviceKeyId the paired device key identifier
 * @param devicePublicKey the paired canonical SPKI DER key in Base64
 * @param scopes what the session may do
 */
@SuppressWarnings("PMD.CommentSize")
public record SessionPrincipal(UUID sessionId, String attemptId, String studentId, String deviceKeyId,
        String devicePublicKey, Set<SessionScope> scopes) {

    /** Name of the request attribute the token filter stores the principal in. */
    public static final String ATTRIBUTE = "assessment.sessionPrincipal";
}

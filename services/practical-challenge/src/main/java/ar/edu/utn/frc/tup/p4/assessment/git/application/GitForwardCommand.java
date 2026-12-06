package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;

import java.io.InputStream;
import java.util.UUID;

/**
 * A validated Git request ready to be relayed. It carries the attempt resolved from
 * the authenticated session, never from the request, and the streaming body of the
 * client with the safe headers the proxy forwards.
 *
 * @param sessionId the session of the token
 * @param attemptId the attempt of the session
 * @param request the matched Smart HTTP endpoint
 * @param body the client body, null for a request without one
 * @param bodyLength the declared body length, negative when unknown
 * @param contentType the client Content-Type, may be null
 * @param accept the client Accept, may be null
 * @param gitProtocol the client Git-Protocol, may be null
 * @param clientTrigger the declared push trigger, may be null
 * @param deadlineUpload the authorized reservation, or null for ordinary Git
 */
@SuppressWarnings("PMD.CommentSize")
public record GitForwardCommand(UUID sessionId, String attemptId, GitSmartRequest request,
        InputStream body, long bodyLength, String contentType, String accept, String gitProtocol,
        String clientTrigger, DeadlineUploadClaim deadlineUpload) {
}

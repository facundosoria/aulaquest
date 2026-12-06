package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;

import java.util.UUID;

/**
 * What the Git authentication filter leaves for the controller once the request is
 * authenticated: the session, the attempt and the matched endpoint. The controller
 * never re-reads the path or the identity, so a caller cannot change them.
 *
 * @param sessionId the authenticated session
 * @param attemptId the attempt of the session
 * @param studentId the student of the session
 * @param request the matched Smart HTTP endpoint
 * @param deadlineUpload the authorized reservation, or null for ordinary Git
 */
@SuppressWarnings("PMD.CommentSize")
public record GitSessionContext(UUID sessionId, String attemptId, String studentId, GitSmartRequest request,
        DeadlineUploadClaim deadlineUpload) {

    /** Name of the request attribute that carries the context. */
    public static final String ATTRIBUTE = "assessment.gitSessionContext";
}

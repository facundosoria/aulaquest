package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.UUID;

/**
 * The result of matching a request path against the three Smart HTTP endpoints
 * (GIT-001): the session the path names and the endpoint it matched. The
 * repository itself is never taken from the path; it comes from the session's
 * attempt (GIT-002).
 *
 * @param sessionId the session named by the path
 * @param service the Smart HTTP endpoint that matched
 */
@SuppressWarnings("PMD.CommentSize")
public record GitSmartRequest(UUID sessionId, GitService service) {
}

package ar.edu.utn.frc.tup.p4.assessment.session.application;

import java.time.Instant;

/** Issues the Users assessment credential for an attempt. */
public interface AssessmentAccessTokenIssuerPort {

    /**
     * Requests an assessment access token from Users.
     * @param studentId student that owns the attempt
     * @param attemptId attempt the token is bound to
     * @param expiresAt requested token expiration, capped at deadline plus flush grace
     * @return issued assessment token
     */
    AssessmentAccessToken issue(String studentId, String attemptId, Instant expiresAt);
}

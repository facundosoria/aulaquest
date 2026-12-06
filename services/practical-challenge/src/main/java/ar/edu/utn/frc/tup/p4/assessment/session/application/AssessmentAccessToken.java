package ar.edu.utn.frc.tup.p4.assessment.session.application;

import java.time.Instant;

/**
 * Assessment credential issued by Users for an attempt.
 *
 * @param accessToken signed token value
 * @param tokenType token type returned by Users
 * @param expiresAt token expiration returned by Users
 * @param jti token identifier returned by Users
 */
public record AssessmentAccessToken(String accessToken, String tokenType, Instant expiresAt, String jti) {

    @Override
    public String toString() {
        return "AssessmentAccessToken[tokenType=" + tokenType + ", expiresAt=" + expiresAt + ", jti=" + jti + "]";
    }
}

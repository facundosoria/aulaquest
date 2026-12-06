package ar.edu.utn.frc.tup.p4.assessment.session.application;

import java.time.Instant;

/**
 * The new Users-issued assessment JWT of a renewal. It appears only here and in the response, and
 * {@code toString} hides it so it cannot reach a log by accident.
 *
 * @param sessionToken the new assessment JWT, returned once
 * @param expiresAt moment the new JWT expires
 */
@SuppressWarnings("PMD.CommentSize")
public record TokenRefreshResult(String sessionToken, Instant expiresAt) {

    @Override
    public String toString() {
        return "TokenRefreshResult[expiresAt=" + expiresAt + "]";
    }
}

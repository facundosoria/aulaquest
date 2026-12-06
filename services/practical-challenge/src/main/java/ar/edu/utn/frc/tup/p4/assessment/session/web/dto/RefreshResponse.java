package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.session.application.TokenRefreshResult;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * The new token of a renewal. {@code toString} hides the token so it cannot reach a
 * log by accident.
 *
 * @param sessionToken the new Users-issued assessment JWT
 * @param expiresAt moment the new token stops working
 */
@Schema(description = "Renewed session token")
@SuppressWarnings("PMD.CommentSize")
public record RefreshResponse(@JsonProperty("session_token") String sessionToken,
        @JsonProperty("expires_at") Instant expiresAt) {

    /**
     * Gives the response for a renewal.
     * @param result what the renewal produced
     * @return the response
     */
    public static RefreshResponse from(TokenRefreshResult result) {
        return new RefreshResponse(result.sessionToken(), result.expiresAt());
    }

    @Override
    public String toString() {
        return "RefreshResponse[expiresAt=" + expiresAt + "]";
    }
}

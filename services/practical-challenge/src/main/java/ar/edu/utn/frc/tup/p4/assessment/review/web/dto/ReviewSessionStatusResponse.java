package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Lifecycle of the desktop review token: when it expires, when it can be extended and whether the
 * next extension is allowed. It never carries the token or any student data.
 *
 * @param active whether a desktop review token is alive
 * @param expiresAt moment the token stops working
 * @param extendableAt moment the extension window opens
 * @param canExtend whether an extension is allowed now
 * @param maxExpiresAt absolute cap of the session
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewSessionStatusResponse(
        @JsonProperty("active") boolean active,
        @JsonProperty("expires_at") @JsonInclude(JsonInclude.Include.NON_NULL) Instant expiresAt,
        @JsonProperty("extendable_at") @JsonInclude(JsonInclude.Include.NON_NULL) Instant extendableAt,
        @JsonProperty("can_extend") boolean canExtend,
        @JsonProperty("max_expires_at") @JsonInclude(JsonInclude.Include.NON_NULL) Instant maxExpiresAt) {

    /**
     * No live desktop review for the caller.
     * @return the inactive status
     */
    public static ReviewSessionStatusResponse inactive() {
        return new ReviewSessionStatusResponse(false, null, null, false, null);
    }
}

package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Idempotent technical-abort command for a practical attempt that never activated.
 *
 * @param attemptId Motor attempt identity
 * @param abortKey stable abort identity reused by every retry
 * @param reason stable technical reason code
 * @param detail optional human-readable detail
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptAbortRequest(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("abort_key")
        UUID abortKey,

        @JsonProperty("reason")
        String reason,

        @JsonProperty("detail")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String detail) {
}

package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Body of the renewal of a session token. Every field is checked by the service.
 *
 * @param signedAt moment the app signed the request, an ISO-8601 instant, signed as sent
 * @param signature Ed25519 signature in base64 over
 *        {@code "tpi-assessment-refresh\n" + sessionId + "\n" + signedAt}, made with the device key
 */
@Schema(description = "Signed renewal of a session token")
@SuppressWarnings("PMD.CommentSize")
public record RefreshRequest(
        @JsonProperty("signed_at")
        @Schema(example = "2026-10-03T12:00:00Z") String signedAt,
        @Schema(description = "Ed25519 signature, base64") String signature) {
}

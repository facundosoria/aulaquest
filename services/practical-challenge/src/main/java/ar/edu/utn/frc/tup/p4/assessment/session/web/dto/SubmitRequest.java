package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Body of the submit of the desktop app (CON-208, S3-HU16): the device of the current session proves
 * it is the one submitting. It carries no sha and no files, the head is still read by the server.
 *
 * @param sessionId the session of the app, which must be the current one of the attempt
 * @param signedAt moment the app signed the request, an ISO-8601 instant, signed as sent
 * @param signature Ed25519 signature in base64 over
 *        {@code "tpi-assessment-submit\n" + sessionId + "\n" + signedAt}, made with the device key
 */
@Schema(description = "Submit signed by the device of the current session")
@SuppressWarnings("PMD.CommentSize")
public record SubmitRequest(
        @JsonProperty("session_id")
        @Schema(example = "5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d") String sessionId,
        @JsonProperty("signed_at")
        @Schema(example = "2026-10-16T12:00:00Z") String signedAt,
        @Schema(description = "Ed25519 signature, base64") String signature) {
}

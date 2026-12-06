package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Body of the deadline upload claim of the desktop app (SES-019): the device of the current session proves
 * it sealed this commit at the academic deadline. The request reserves a commit; it grants no Git write and
 * freezes nothing by itself.
 *
 * @param sessionId the session of the app, which must be the current one of the attempt
 * @param commitSha the commit the desktop sealed at the deadline, lowercase hexadecimal
 * @param signedAt moment the app signed the request, an ISO-8601 instant, signed as sent
 * @param signature Ed25519 signature in base64 over {@code "tpi-assessment-deadline-upload\n" + attemptId +
 *        "\n" + sessionId + "\n" + commitSha + "\n" + signedAt}, made with the device key
 */
@Schema(description = "Deadline upload signed by the device of the current session")
@SuppressWarnings("PMD.CommentSize")
public record DeadlineUploadRequest(
        @JsonProperty("session_id")
        @Schema(example = "5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d") String sessionId,
        @JsonProperty("commit_sha")
        @Schema(example = "0123456789abcdef0123456789abcdef01234567") String commitSha,
        @JsonProperty("signed_at")
        @Schema(example = "2026-10-16T12:00:00Z") String signedAt,
        @Schema(description = "Ed25519 signature, base64") String signature) {
}

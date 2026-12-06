package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * One-time code that opens a reviewed attempt in the desktop app.
 *
 * @param code the code as shown to the teacher, {@code XXXX-XXXX}
 * @param expiresAt moment the code stops being valid
 * @param launchUri link that opens the desktop app with the code and its ticket
 * @param reviewTicket short signed proof that the code was issued to an authenticated teacher session
 * @param downloadUrl teacher-authenticated archive, absent while it is not offered
 * @param windowsLaunchCommand one-line PowerShell command, absent without a launch-script origin
 * @param unixLaunchCommand one-line shell command, absent without a launch-script origin
 */
@Schema(description = "One-time code to open a reviewed attempt in the desktop app")
@SuppressWarnings("PMD.CommentSize")
public record ReviewSessionResponse(
        @JsonProperty("code") @Schema(example = "7KQ2-M9XP") String code,
        @JsonProperty("expires_at") @Schema(example = "2026-10-03T14:05:00Z") Instant expiresAt,
        @JsonProperty("launch_uri") @Schema(example = "tpi-assessment://review?code=7KQ2-M9XP") String launchUri,
        @JsonProperty("review_ticket") String reviewTicket,
        @JsonProperty("download_url") @JsonInclude(JsonInclude.Include.NON_NULL) String downloadUrl,
        @JsonProperty("windows_launch_command") @JsonInclude(JsonInclude.Include.NON_NULL)
        String windowsLaunchCommand,
        @JsonProperty("unix_launch_command") @JsonInclude(JsonInclude.Include.NON_NULL)
        String unixLaunchCommand) {

    @Override
    public String toString() {
        return "ReviewSessionResponse[expiresAt=" + expiresAt + "]";
    }
}

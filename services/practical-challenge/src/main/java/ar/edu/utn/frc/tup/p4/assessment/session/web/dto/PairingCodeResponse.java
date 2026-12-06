package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Pairing code issued for an attempt (CON-205). {@code toString} hides the code
 * and the link, so neither can reach a log by accident.
 *
 * @param code the code as shown to the student, {@code XXXX-XXXX}
 * @param expiresAt moment the code stops being valid
 * @param launchUri link that opens the desktop app with the code
 * @param desktopImageRef pinned image of the desktop app the web puts in the {@code docker run}
 *        it shows (container mode); absent when no image is configured
 * @param windowsLaunchCommand one-line PowerShell command ({@code irm URL | iex}) that runs the app
 *        through the launch script; absent unless {@code app.assessment.desktop.launch-script-base-url} is set
 * @param unixLaunchCommand one-line shell command ({@code curl -fsSL URL | sh}) for Linux; absent under
 *        the same condition
 */
@Schema(description = "One-time code to open an attempt in the desktop app")
@SuppressWarnings("PMD.CommentSize")
public record PairingCodeResponse(
        @Schema(example = "7KQ2-M9XP") String code,
        @JsonProperty("expires_at")
        @Schema(example = "2026-10-03T14:05:00Z") Instant expiresAt,
        @JsonProperty("launch_uri")
        @Schema(example = "tpi-assessment://pair?code=7KQ2-M9XP") String launchUri,
        @JsonProperty("desktop_image_ref")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(example = "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5")
        String desktopImageRef,
        @JsonProperty("windows_launch_command")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(example = "irm <url> | iex")
        String windowsLaunchCommand,
        @JsonProperty("unix_launch_command")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(example = "curl -fsSL <url> | sh")
        String unixLaunchCommand) {

    @Override
    public String toString() {
        return "PairingCodeResponse[expiresAt=" + expiresAt + "]";
    }
}

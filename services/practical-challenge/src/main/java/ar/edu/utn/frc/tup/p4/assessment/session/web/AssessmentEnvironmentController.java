package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * Public answer with the practical environment of the platform: the image of the desktop app the
 * student runs in Docker, the requirements the install script checks, when the deployment can offer
 * them, the one-line installers and the one-line commands that open the app, in the requested language,
 * and the readiness of each toolchain the platform runs. It is the general image, the same
 * for every practical challenge, whatever its type or language: exactly the
 * {@code app.assessment.desktop.image-ref} the pairing-codes answer carries as
 * {@code desktop_image_ref}.
 *
 * <p>It exists so a course can show the download before any attempt exists. It is public like the
 * launch scripts because the image is not a secret: every student receives it when pairing, and
 * knowing it does not grant access to any attempt. It never issues a code and never touches an
 * attempt.
 */
@RestController
@RequestMapping("${app.api.public-path}/assessment/environment")
@RequiredArgsConstructor
@Tag(name = "Assessment environment (public)",
        description = "Practical environment of the platform (desktop image)")
@SuppressWarnings("PMD.CommentSize")
public class AssessmentEnvironmentController {

    /** Image of the desktop app. */
    private final DesktopAppProperties desktopApp;

    /** Requirements the install script checks. */
    private final DesktopRequirementsProperties requirements;

    /** Builds the one-line installers and the one-line open commands. */
    private final InstallCommandFactory installCommands;

    /** Readiness of the toolchains the platform runs. */
    private final ToolchainAnswers toolchains;

    /**
     * Answers the practical environment.
     * @param lang language of the install and open commands; missing or unknown means English
     * @return the pinned image (or {@code image_ref: null} while none is configured), the
     *         requirements, the install commands and the open commands (or {@code null} when they are
     *         not offered) and the toolchains, each ready or not configured
     */
    @Operation(
            summary = "Practical environment",
            description = "Pinned image of the desktop app shared by every practical challenge, the "
                    + "requirements the install script checks, the localized one-line installers, the "
                    + "one-line open commands that start the app without a pairing code, and the readiness "
                    + "of each toolchain (java, node, csharp). image_ref is null while the team has not "
                    + "published one; install_commands and open_commands are null while no public base URL "
                    + "is configured or while the image is a local id. A toolchain is {status: ready, "
                    + "image_ref} or {status: not-configured, missing_property}: an absent, blank or unpinned "
                    + "image setting is reported by name, never by value, and never fails the answer.")
    @ApiResponse(responseCode = "200", description = "The practical environment",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = AssessmentEnvironmentResponse.class)))
    @GetMapping
    public ResponseEntity<AssessmentEnvironmentResponse> environment(
            @RequestParam(name = "lang", required = false) String lang) {
        InstallLanguage language = InstallLanguage.of(lang);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new AssessmentEnvironmentResponse(
                        desktopApp.configuredImageRef().orElse(null),
                        requirementsAnswer(),
                        installCommandsFor(language),
                        openCommandsFor(language),
                        toolchains.answer()));
    }

    private AssessmentEnvironmentResponse.Requirements requirementsAnswer() {
        return new AssessmentEnvironmentResponse.Requirements(
                new AssessmentEnvironmentResponse.Machine(requirements.minRamGb(),
                        requirements.minDiskGb(), requirements.minCpuCores()),
                new AssessmentEnvironmentResponse.Machine(requirements.recommendedRamGb(),
                        requirements.recommendedDiskGb(), requirements.recommendedCpuCores()),
                requirements.minDockerVersion(),
                requirements.minWindowsBuild());
    }

    private AssessmentEnvironmentResponse.InstallCommands installCommandsFor(InstallLanguage language) {
        Optional<String> windows = installCommands.windowsCommand(language);
        Optional<String> linux = installCommands.linuxCommand(language);
        if (windows.isEmpty() || linux.isEmpty()) {
            return null;
        }
        return new AssessmentEnvironmentResponse.InstallCommands(windows.get(), linux.get());
    }

    private AssessmentEnvironmentResponse.OpenCommands openCommandsFor(InstallLanguage language) {
        Optional<String> windows = installCommands.openWindowsCommand(language);
        Optional<String> linux = installCommands.openLinuxCommand(language);
        if (windows.isEmpty() || linux.isEmpty()) {
            return null;
        }
        return new AssessmentEnvironmentResponse.OpenCommands(windows.get(), linux.get());
    }
}

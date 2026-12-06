package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Public route that serves the installer of the macOS microVM app, the one a student pipes into a shell:
 * {@code curl -fsSL '...' | sh}. Unlike the launch scripts it needs no pairing code, because it installs
 * the app and nothing about an attempt; it shares their per-source rate limit.
 *
 * <p>Errors are answered here as plain text, never as problem+json, because the body goes into a shell:
 * an app that is not published yet is a 200 with a script that prints why, and only the rate limit (429 with
 * {@code Retry-After}) and an unexpected failure (503) use an error status.
 */
@Slf4j
@Tag(name = "Assessment launch scripts (public)",
        description = "One-line launcher of the desktop app (no X-Assessment-Contract header)")
@RestController
@RequestMapping("${app.api.public-path}/assessment/launch")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class VmInstallScriptController {

    /** Query parameter that picks the language of the installer. */
    private static final String LANG = "lang";

    /** Media type name the API documentation uses. */
    private static final String PLAIN = MediaType.TEXT_PLAIN_VALUE;

    /** Schema type of a plain text body. */
    private static final String STRING = "string";

    /** Status code of an answer with a body. */
    private static final String OK = "200";

    /** Status code of the rate limit. */
    private static final String TOO_MANY = "429";

    /** Description of the rate limited answer. */
    private static final String RATE_LIMITED = "Too many requests from this source, with Retry-After";

    /** Media type of every answer. */
    private static final MediaType TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    /** Body of the 503 answer. */
    private static final String UNAVAILABLE = "The installer is temporarily unavailable. "
            + "Try again in a minute.\n";

    /** Where the macOS app is published. */
    private final VmReleaseProperties release;

    /** Builds the one-line command that runs the installer. */
    private final VmInstallCommandFactory installCommands;

    /** Limit per source of the script routes. */
    private final LaunchScriptRateLimiter rateLimiter;

    /** Works out the source of a request. */
    private final ClientIpResolver clientIps;

    /** Responses shared by all installer endpoints. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "The installer, or a script that prints why not",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = TOO_MANY, description = RATE_LIMITED,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = "503", description = "Temporarily unavailable",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING)))
    })
    private @interface InstallerResponses { }

    /**
     * Serves the macOS installer.
     * @param request the HTTP request, to tell its source
     * @param lang {@code EN}, {@code ES} or {@code PT}; missing or unknown means English
     * @return the installer, or a script that explains why there is none
     */
    @Operation(
            summary = "Installer of the macOS microVM app",
            description = "Text script for 'curl -fsSL <url> | sh'. Downloads the published app, checks its "
                    + "SHA-256 and installs it for the current user. When the app is not published yet the "
                    + "answer is 200 with a script that prints the message.")
    @InstallerResponses
    @GetMapping("/install-vm.sh")
    public ResponseEntity<String> install(HttpServletRequest request,
            @RequestParam(name = LANG, required = false) String lang) {
        return serve(request, () -> VmInstallScriptRenderer.render(release, InstallLanguage.of(lang)));
    }

    /**
     * Serves the installer of a Mac with an Apple chip, which stops on an Intel Mac.
     * @param request the HTTP request, to tell its source
     * @param lang {@code EN}, {@code ES} or {@code PT}; missing or unknown means English
     * @return the installer, or a script that explains why there is none
     */
    @Operation(
            summary = "Installer of the macOS microVM app for an Apple chip",
            description = "Like install-vm.sh, but it installs the Apple chip app only: on an Intel Mac it "
                    + "stops and says which command to use.")
    @InstallerResponses
    @GetMapping("/install-vm-apple.sh")
    public ResponseEntity<String> installApple(HttpServletRequest request,
            @RequestParam(name = LANG, required = false) String lang) {
        return serve(request, () -> VmInstallScriptRenderer.render(release, MacChip.APPLE,
                InstallLanguage.of(lang)));
    }

    /**
     * Serves the installer of a Mac with an Intel processor, which stops on a Mac with an Apple chip.
     * @param request the HTTP request, to tell its source
     * @param lang {@code EN}, {@code ES} or {@code PT}; missing or unknown means English
     * @return the installer, or a script that explains why there is none
     */
    @Operation(
            summary = "Installer of the macOS microVM app for an Intel processor",
            description = "Like install-vm.sh, but it installs the Intel app only: on a Mac with an Apple chip "
                    + "it stops and says which command to use.")
    @InstallerResponses
    @GetMapping("/install-vm-intel.sh")
    public ResponseEntity<String> installIntel(HttpServletRequest request,
            @RequestParam(name = LANG, required = false) String lang) {
        return serve(request, () -> VmInstallScriptRenderer.render(release, MacChip.INTEL,
                InstallLanguage.of(lang)));
    }

    private ResponseEntity<String> serve(HttpServletRequest request, Supplier<String> script) {
        try {
            rateLimiter.acquire(clientIps.resolve(request));
            return text(HttpStatus.OK, script.get(), null);
        } catch (SourceRateLimitedException limited) {
            return text(HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Try again in "
                    + limited.getRetryAfterSeconds() + " seconds.\n",
                    String.valueOf(limited.getRetryAfterSeconds()));
        } catch (RuntimeException failure) {
            log.warn("Installer not served: {}", failure.getClass().getSimpleName());
            return text(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, null);
        }
    }

    /**
     * Gives the one-line command that installs the macOS app, so the launch page can show it before the
     * student asks for a pairing code: installing takes minutes and a code lasts five.
     * @param request the HTTP request, to tell its source
     * @param chip {@code apple} or {@code intel} for the command of one kind of Mac; without it, the command
     *        whose installer picks the archive for the Mac it runs on
     * @param lang {@code EN}, {@code ES} or {@code PT}; missing or unknown means English
     * @return the command, 204 when the app is not published yet (for that chip), or 400 for another chip
     */
    @Operation(
            summary = "Command that installs the macOS microVM app",
            description = "The 'curl -fsSL <url> | sh' line the launch page shows. It needs no pairing code. "
                    + "With chip=apple or chip=intel, the command of that kind of Mac. 204 while the app is not "
                    + "published (for that chip).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "The command",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = "204", description = "The app is not published yet"),
            @ApiResponse(responseCode = "400", description = "A chip other than apple or intel",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = TOO_MANY, description = RATE_LIMITED,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING)))
    })
    @GetMapping("/install-command")
    public ResponseEntity<String> installCommand(HttpServletRequest request,
            @RequestParam(name = "chip", required = false) String chip,
            @RequestParam(name = LANG, required = false) String lang) {
        Optional<MacChip> macChip = MacChip.of(chip);
        if (chip != null && macChip.isEmpty()) {
            return text(HttpStatus.BAD_REQUEST, "Unknown chip: use apple or intel.\n", null);
        }
        try {
            rateLimiter.acquire(clientIps.resolve(request));
        } catch (SourceRateLimitedException limited) {
            return text(HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Try again in "
                    + limited.getRetryAfterSeconds() + " seconds.\n",
                    String.valueOf(limited.getRetryAfterSeconds()));
        }
        InstallLanguage language = InstallLanguage.of(lang);
        return macChip.map(kind -> installCommands.installCommand(kind, language))
                .orElseGet(() -> installCommands.installCommand(language))
                .map(command -> text(HttpStatus.OK, command, null))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    private static ResponseEntity<String> text(HttpStatus status, String body, String retryAfter) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .contentType(TEXT_UTF8)
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff");
        if (retryAfter != null) {
            builder.header(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return builder.body(body);
    }
}

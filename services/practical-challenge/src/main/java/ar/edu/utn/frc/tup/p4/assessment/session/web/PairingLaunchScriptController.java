package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer.Shell;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

/**
 * Public routes that serve the launch script a student pipes into a shell: {@code irm '...' | iex} on
 * Windows PowerShell, {@code curl -fsSL '...' | bash} on Linux. The script does what the long
 * {@code docker run} of the web page does, with friendly pre-checks, and runs the installer first when the
 * computer does not have the app image yet. {@code ?lang=en|es|pt} picks the language of its messages
 * (English by default); like the installer's, it only selects a bundle and never reaches the script as text.
 *
 * <p>The pairing code is the credential and travels in the query string. These routes only LOOK at the
 * code ({@link PairingCodeService#isLive}): they never consume it, so the desktop app can still exchange
 * it. {@code RequestLogFilter} logs the path without the query and nothing here logs the code. The open
 * routes ({@code open.ps1}, {@code open.sh}) take only the language: they start the configured image
 * without a code, and whatever else the request carries is ignored.
 *
 * <p>Errors are answered inside this controller, never by {@code SessionExceptionHandler}: a problem+json
 * body would break {@code iex} and {@code bash}. An unusable code or a missing image is a 200 with a small
 * script that prints the {@code APP-Exx} error and stops without closing the student's shell; only the rate limit (429
 * with {@code Retry-After}) and an unexpected failure (503) use an error status, both as one line of plain
 * text.
 */
@Slf4j
@Tag(name = "Assessment launch scripts (public)",
        description = "One-line launcher of the desktop app (no X-Assessment-Contract header)")
@RestController
@RequestMapping("${app.api.public-path}/assessment/launch")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class PairingLaunchScriptController {

    /** Media type name the API documentation uses. */
    private static final String PLAIN = MediaType.TEXT_PLAIN_VALUE;

    /** Schema type of a plain text body. */
    private static final String STRING = "string";

    /** Response code of an answer that carries the script. */
    private static final String OK_CODE = "200";

    /** Response code of a source over its limit. */
    private static final String RATE_LIMITED_CODE = "429";

    /** Response code of an unexpected failure. */
    private static final String UNAVAILABLE_CODE = "503";

    /** Documented meaning of the rate limit answer. */
    private static final String RATE_LIMITED_DESCRIPTION = "Too many requests from this source, with Retry-After";

    /** Documented meaning of the unexpected failure answer. */
    private static final String UNAVAILABLE_DESCRIPTION = "Temporarily unavailable";

    /** Media type of every answer. */
    private static final MediaType TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    /** Body of the 503 answer. */
    private static final String UNAVAILABLE = "The launch script is temporarily unavailable. "
            + "Try again in a minute, or use the command shown on the web page.\n";

    /** Pairing code use case. */
    private final PairingCodeService codes;

    /** Image of the desktop app. */
    private final DesktopAppProperties desktopApp;

    /** What the installer checks when the computer does not have the app yet. */
    private final DesktopRequirementsProperties requirements;

    /** Limit per source of the script routes. */
    private final LaunchScriptRateLimiter rateLimiter;

    /** Works out the source of a request. */
    private final ClientIpResolver clientIps;

    /**
     * Serves the PowerShell launcher.
     * @param code the pairing code, {@code XXXX-XXXX}
     * @param lang language of the messages; missing or unknown means English
     * @param request the HTTP request, to tell its source
     * @return the script, or a script that explains why there is none
     */
    @Operation(
            summary = "Launch script for Windows PowerShell",
            description = "Text script for 'irm <url> | iex'. Looks at the code without consuming it. Problems "
                    + "with the code or the image are answered with 200 and a script that prints the message.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK_CODE, description = "The launcher, or a script that prints why not",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = RATE_LIMITED_CODE, description = RATE_LIMITED_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING)))
    })
    @GetMapping("/run.ps1")
    public ResponseEntity<String> launchPowerShell(
            @Parameter(description = "Pairing code, XXXX-XXXX", example = "7KQX-M2XP")
            @RequestParam(name = "code", required = false) String code,
            @Parameter(description = "Language of the messages: en (default), es or pt", example = "es")
            @RequestParam(name = "lang", required = false) String lang,
            HttpServletRequest request) {
        return serve(request, () -> pairingScript(Shell.POWERSHELL, code, InstallLanguage.of(lang)));
    }

    /**
     * Serves the bash launcher (Linux).
     * @param code the pairing code, {@code XXXX-XXXX}
     * @param lang language of the messages; missing or unknown means English
     * @param request the HTTP request, to tell its source
     * @return the script, or a script that explains why there is none
     */
    @Operation(
            summary = "Launch script for Linux",
            description = "Text script for 'curl -fsSL <url> | bash'. Looks at the code without consuming it. "
                    + "Problems with the code or the image are answered with 200 and a script that prints "
                    + "the message.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK_CODE, description = "The launcher, or a script that prints why not",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = RATE_LIMITED_CODE, description = RATE_LIMITED_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING)))
    })
    @GetMapping("/run.sh")
    public ResponseEntity<String> launchPosix(
            @Parameter(description = "Pairing code, XXXX-XXXX", example = "7KQX-M2XP")
            @RequestParam(name = "code", required = false) String code,
            @Parameter(description = "Language of the messages: en (default), es or pt", example = "es")
            @RequestParam(name = "lang", required = false) String lang,
            HttpServletRequest request) {
        return serve(request, () -> pairingScript(Shell.POSIX, code, InstallLanguage.of(lang)));
    }

    /**
     * Serves the PowerShell launcher that starts the app without a pairing code. It takes only the language.
     * @param lang language of the messages; missing or unknown means English
     * @param request the HTTP request, to tell its source
     * @return the script, or a script that explains why there is none
     */
    @Operation(
            summary = "Open script for Windows PowerShell",
            description = "Text script for 'irm <url> | iex' that starts the configured app image without a "
                    + "pairing code. Only lang (en, es, pt) changes it. A missing image is answered with 200 and a "
                    + "script that prints the message.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK_CODE, description = "The open launcher, or a script that prints why not",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = RATE_LIMITED_CODE, description = RATE_LIMITED_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING)))
    })
    @GetMapping("/open.ps1")
    public ResponseEntity<String> openPowerShell(
            @Parameter(description = "Language of the messages: en (default), es or pt", example = "es")
            @RequestParam(name = "lang", required = false) String lang,
            HttpServletRequest request) {
        return serve(request, () -> LaunchScriptRenderer.renderOpen(Shell.POWERSHELL, configuredImage(),
                InstallLanguage.of(lang), requirements));
    }

    /**
     * Serves the bash launcher that starts the app without a pairing code (Linux). It takes only the
     * language.
     * @param lang language of the messages; missing or unknown means English
     * @param request the HTTP request, to tell its source
     * @return the script, or a script that explains why there is none
     */
    @Operation(
            summary = "Open script for Linux",
            description = "Text script for 'curl -fsSL <url> | bash' that starts the configured app image "
                    + "without a pairing code. Only lang (en, es, pt) changes it. A missing image is answered "
                    + "with 200 and a script that prints the message.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK_CODE, description = "The open launcher, or a script that prints why not",
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = RATE_LIMITED_CODE, description = RATE_LIMITED_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PLAIN, schema = @Schema(type = STRING)))
    })
    @GetMapping("/open.sh")
    public ResponseEntity<String> openPosix(
            @Parameter(description = "Language of the messages: en (default), es or pt", example = "es")
            @RequestParam(name = "lang", required = false) String lang,
            HttpServletRequest request) {
        return serve(request, () -> LaunchScriptRenderer.renderOpen(Shell.POSIX, configuredImage(),
                InstallLanguage.of(lang), requirements));
    }

    /**
     * Renders the pairing launcher for a code, looking at the code without consuming it.
     * @param shell the shell the script is for
     * @param code the code as the student sent it, possibly null
     * @param language language of the messages
     * @return the script, or the invalid-code script when the code is not live
     */
    private String pairingScript(Shell shell, String code, InstallLanguage language) {
        return codes.isLive(code)
                ? LaunchScriptRenderer.render(shell, code, configuredImage(), language, requirements)
                : LaunchScriptRenderer.invalidCode(shell, language);
    }

    private String configuredImage() {
        return desktopApp.configuredImageRef().orElse(null);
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
            log.warn("Launch script not served: {}", failure.getClass().getSimpleName());
            return text(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, null);
        }
    }

    /**
     * Builds an answer with the headers every answer carries, whatever its status.
     * @param status the HTTP status
     * @param body the one-line text or the script
     * @param retryAfter seconds for the {@code Retry-After} header, or null for none
     * @return the answer
     */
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

package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewSessionService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.assessment.session.web.InstallLanguage;
import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer;
import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer.Shell;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;

import lombok.RequiredArgsConstructor;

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

/**
 * Public routes that serve the one-line command a teacher runs to start the desktop app in
 * reviewer mode: {@code irm '...' | iex} on Windows PowerShell, {@code curl -fsSL '...' | sh} on
 * Linux.
 *
 * <p>The review code is the credential and travels in the query string. These routes only look at
 * it: the exchange consumes it once. Errors are answered as a small script that prints the message
 * and stops, so {@code iex} and {@code sh} never break on a problem+json body.</p>
 */
@Tag(name = "Attempt review launch (public)", description = "One-line launcher of the desktop reviewer mode")
@RestController
@RequestMapping("${app.api.public-path}/review/launch")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ReviewLaunchScriptController {

    /** Media type of every answer. */
    private static final MediaType TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    /** Body of the 503 answer. */
    private static final String UNAVAILABLE = "The review launcher is temporarily unavailable. "
            + "Try again in a minute.\n";

    /** Response code of an answer that carries the script. */
    private static final String OK_CODE = "200";

    /** Response code of a source over its limit. */
    private static final String RATE_LIMITED_CODE = "429";

    /** Response code of an unexpected failure. */
    private static final String UNAVAILABLE_CODE = "503";

    /** Review codes. */
    private final ReviewSessionService sessions;

    /** Image of the desktop app. */
    private final DesktopAppProperties desktopApp;

    /** Limit per source of the script routes. */
    private final LaunchScriptRateLimiter rateLimiter;

    /** Works out the source of a request. */
    private final ClientIpResolver clientIps;

    /** What the installer checks when this computer does not have the app yet. */
    private final DesktopRequirementsProperties requirements;

    /**
     * Serves the PowerShell launcher. The code is asked by the script, so it never travels in the URL.
     * @param request the HTTP request, to tell its source
     * @param lang language of the messages; missing or unknown means English
     * @return the script, or a script that explains why there is none
     */
    @Operation(summary = "Review launch script for Windows PowerShell",
            description = "Text script for 'irm <url> | iex'. The script asks for the review code, so it never "
                    + "travels in the URL that reaches this route.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "The launcher, or a script that prints why not",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = RATE_LIMITED_CODE, description = "Too many requests from this source"),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = "Temporarily unavailable")
    })
    @GetMapping("/run.ps1")
    public ResponseEntity<String> launchPowerShell(HttpServletRequest request,
            @RequestParam(name = "lang", required = false) String lang) {
        return serve(request, Shell.POWERSHELL, lang);
    }

    /**
     * Serves the bash launcher. The code is asked by the script, so it never travels in the URL.
     * @param request the HTTP request, to tell its source
     * @param lang language of the messages; missing or unknown means English
     * @return the script, or a script that explains why there is none
     */
    @Operation(summary = "Review launch script for Linux",
            description = "Text script for 'curl -fsSL <url> | bash'. The script asks for the review code, so it "
                    + "never travels in the URL that reaches this route.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "The launcher, or a script that prints why not",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = "string"))),
            @ApiResponse(responseCode = RATE_LIMITED_CODE, description = "Too many requests from this source"),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = "Temporarily unavailable")
    })
    @GetMapping("/run.sh")
    public ResponseEntity<String> launchPosix(HttpServletRequest request,
            @RequestParam(name = "lang", required = false) String lang) {
        return serve(request, Shell.POSIX, lang);
    }

    private ResponseEntity<String> serve(HttpServletRequest request, Shell shell, String lang) {
        try {
            rateLimiter.acquire(clientIps.resolve(request));
            String image = desktopApp.configuredImageRef().orElse(null);
            return script(LaunchScriptRenderer.renderReview(shell, image, InstallLanguage.of(lang), requirements));
        } catch (SourceRateLimitedException limited) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(limited.getRetryAfterSeconds()))
                    .cacheControl(CacheControl.noStore())
                    .contentType(TEXT_UTF8)
                    .body("The review launcher is rate limited. Try again in "
                            + limited.getRetryAfterSeconds() + " seconds.\n");
        } catch (RuntimeException failure) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .cacheControl(CacheControl.noStore())
                    .contentType(TEXT_UTF8)
                    .body(UNAVAILABLE);
        }
    }

    private static ResponseEntity<String> script(String body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(TEXT_UTF8)
                .body(body);
    }
}

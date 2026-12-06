package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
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
import java.util.function.Supplier;

/**
 * Public routes that serve the installer of the IDE image for Windows and Linux, the one a student
 * pipes into a shell: {@code irm '...' | iex} or {@code curl -fsSL '...' | bash}. Like the macOS
 * installer they need no pairing code, because they install the image and nothing about an attempt;
 * they share the per-source rate limit of the launch scripts.
 *
 * <p>Errors are answered here as plain text, never as problem+json, because the body goes into a
 * shell: an image that is not published yet is a 200 with a script that prints why, and only the rate
 * limit (429 with {@code Retry-After}) and an unexpected failure (503) use an error status. The only
 * value taken from the request is {@code lang}, normalised against a closed list.
 */
@Slf4j
@Tag(name = "Assessment launch scripts (public)",
        description = "One-line installer of the practical IDE image (no X-Assessment-Contract header)")
@RestController
@RequestMapping("${app.api.public-path}/assessment/launch")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class InstallScriptController {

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

    /** The desktop app settings, which hold the image. */
    private final DesktopAppProperties desktopApp;

    /** Requirements the script checks. */
    private final DesktopRequirementsProperties requirements;

    /** Limit per source of the script routes. */
    private final LaunchScriptRateLimiter rateLimiter;

    /** Works out the source of a request. */
    private final ClientIpResolver clientIps;

    /** Responses shared by both installer endpoints. */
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
     * Serves the Windows installer.
     * @param request the HTTP request, to tell its source
     * @param lang {@code EN}, {@code ES} or {@code PT}; missing or unknown means English
     * @return the installer, or a script that explains why there is none
     */
    @Operation(
            summary = "Installer of the practical IDE image for Windows",
            description = "PowerShell script for 'irm <url> | iex', compatible with Windows PowerShell 5.1 and "
                    + "PowerShell 7. It checks the system, Docker, WSL 2 and the resources, then pulls the image. "
                    + "When the image is not published yet the answer is 200 with a script that prints APP-E13.")
    @InstallerResponses
    @GetMapping("/install.ps1")
    public ResponseEntity<String> installPowerShell(HttpServletRequest request,
            @RequestParam(name = "lang", required = false) String lang) {
        InstallLanguage language = InstallLanguage.of(lang);
        return serve(request, () -> InstallScriptRenderer.render(InstallScriptRenderer.Shell.POWERSHELL,
                language, desktopApp, requirements));
    }

    /**
     * Serves the Linux installer.
     * @param request the HTTP request, to tell its source
     * @param lang {@code EN}, {@code ES} or {@code PT}; missing or unknown means English
     * @return the installer, or a script that explains why there is none
     */
    @Operation(
            summary = "Installer of the practical IDE image for Linux",
            description = "Bash script for 'curl -fsSL <url> | bash'. It checks the system, Docker, the graphical "
                    + "session and the resources, then pulls the image. When the image is not published yet the "
                    + "answer is 200 with a script that prints APP-E13.")
    @InstallerResponses
    @GetMapping("/install.sh")
    public ResponseEntity<String> installBash(HttpServletRequest request,
            @RequestParam(name = "lang", required = false) String lang) {
        InstallLanguage language = InstallLanguage.of(lang);
        return serve(request, () -> InstallScriptRenderer.render(InstallScriptRenderer.Shell.BASH,
                language, desktopApp, requirements));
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
            log.warn("Install script not served: {}", failure.getClass().getSimpleName());
            return text(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, null);
        }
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

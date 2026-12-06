package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeAttemptLimiter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExternalBaseUrl;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSourceResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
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
import java.time.Clock;

/**
 * Public routes that serve the short teacher Git launcher: the command returned
 * by the authorization API is only {@code irm '<url>' | iex} or
 * {@code curl -fsS '<url>' | bash}.
 *
 * <p>The one-use bootstrap in the query is the only capability. These routes
 * look at it through the credential service, which validates its hash, expiry,
 * consumption, current owner access and repository binding without writing:
 * neither the bootstrap nor its last-used timestamp is touched. The answer is
 * plain UTF-8 text with {@code no-store} and {@code nosniff} on success and on
 * every error, so a pipeline never receives JSON. An unusable bootstrap gets
 * one generic 404 whose body carries no binding detail.
 *
 * <p>The rate limit is a private instance keyed by the trusted source resolver:
 * inspecting a script never spends the exchange budget.
 */
@Tag(name = "Teacher local Git", description = "Device credentials to clone and push a challenge template from a PC")
@RestController
@RequestMapping("${app.api.public-path}/teacher-git")
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitLaunchScriptController {

    /** Generic answer of an absent, malformed, consumed, expired or rebound bootstrap. */
    public static final String INVALID_SCRIPT = "This teacher Git script is not available. "
            + "Generate a new command from the web page.\n";

    /** Generic answer when the canonical origin or the renderer is unavailable. */
    public static final String UNAVAILABLE = "The teacher Git script is temporarily unavailable. "
            + "Try again in a minute.\n";

    /** Answer when the trusted source is over the launch limit. */
    private static final String RATE_LIMITED = "Too many requests. Try again in %d seconds.\n";

    /** Query parameter that carries the one-use bootstrap. */
    private static final String BOOTSTRAP_PARAMETER = "bootstrap_code";

    /** Longest bootstrap the routes accept, so a forged query cannot inflate the hash input. */
    private static final int MAX_BOOTSTRAP_LENGTH = 128;

    /** Canonical challenge repository path after the private prefix. */
    private static final String CLONE_SUFFIX = "/challenges/%s/git-local/repository.git";

    /** Bootstrap exchange path after the private prefix. */
    private static final String EXCHANGE_SUFFIX = "/git-local/bootstrap/exchange";

    /** Media type of every answer. */
    private static final MediaType TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    /** Header value that stops a browser from sniffing a script as another type. */
    private static final String NOSNIFF = "nosniff";

    /** OpenAPI schema type of the plain-text script and its plain-text refusals. */
    private static final String SCHEMA_TYPE_STRING = "string";

    /** Credential use cases. */
    private final TeacherGitCredentialService service;

    /** Renders the downloadable script; absent only in a partial module wiring. */
    private final ObjectProvider<TeacherGitCloneCommandFactory> commandFactory;

    /** Module configuration, source of the canonical external origin. */
    private final TeacherGitCredentialProperties properties;

    /** Works out the trusted source of the request. */
    private final TeacherGitSourceResolver sources;

    /** Limit of the launch routes, separate from the exchange limit. */
    private final TeacherGitExchangeAttemptLimiter limiter;

    /** Configured private API prefix. */
    private final String privatePath;

    /**
     * Creates the controller.
     * @param credentialService credential use cases
     * @param cloneCommandFactory renders the downloadable script
     * @param credentialProperties module configuration
     * @param sourceResolver trusted source resolver
     * @param clock time source of the launch limit
     * @param configuredPrivatePath configured private API prefix
     */
    public TeacherGitLaunchScriptController(TeacherGitCredentialService credentialService,
            ObjectProvider<TeacherGitCloneCommandFactory> cloneCommandFactory,
            TeacherGitCredentialProperties credentialProperties, TeacherGitSourceResolver sourceResolver,
            Clock clock, @Value("${app.api.private-path}") String configuredPrivatePath) {
        this.service = credentialService;
        this.commandFactory = cloneCommandFactory;
        this.properties = credentialProperties;
        this.sources = sourceResolver;
        this.limiter = new TeacherGitExchangeAttemptLimiter(credentialProperties, clock);
        this.privatePath = configuredPrivatePath.endsWith("/")
                ? configuredPrivatePath.substring(0, configuredPrivatePath.length() - 1) : configuredPrivatePath;
    }

    /**
     * Serves the PowerShell script the short Windows command downloads.
     * @param bootstrapCode the one-use bootstrap, read again from the request to reject duplicates
     * @param request the HTTP request, to resolve its source and the exact query
     * @return the script, or a generic plain-text refusal
     */
    @Operation(summary = "Teacher Git launcher for Windows PowerShell",
            description = "Plain UTF-8 script for 'irm <url> | iex'. Looks at the one-use bootstrap without "
                    + "consuming it. An unusable bootstrap is one generic 404 in plain text, never JSON.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The PowerShell script",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING))),
            @ApiResponse(responseCode = "404", description = "Unusable bootstrap",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING))),
            @ApiResponse(responseCode = "429", description = "Launch limit of this source exceeded",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING))),
            @ApiResponse(responseCode = "503", description = "Launcher temporarily unavailable",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING)))
    })
    @GetMapping("/clone.ps1")
    public ResponseEntity<String> clonePowerShell(
            @Parameter(description = "One-use bootstrap issued by the authorization API")
            @RequestParam(name = BOOTSTRAP_PARAMETER, required = false) String bootstrapCode,
            HttpServletRequest request) {
        return serve(request, bootstrapCode, false);
    }

    /**
     * Serves the Bash script the short macOS/Linux command downloads.
     * @param bootstrapCode the one-use bootstrap, read again from the request to reject duplicates
     * @param request the HTTP request, to resolve its source and the exact query
     * @return the script, or a generic plain-text refusal
     */
    @Operation(summary = "Teacher Git launcher for Bash",
            description = "Plain UTF-8 script for 'curl -fsS <url> | bash'. Looks at the one-use bootstrap "
                    + "without consuming it. An unusable bootstrap is one generic 404 in plain text, never JSON.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The Bash script",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING))),
            @ApiResponse(responseCode = "404", description = "Unusable bootstrap",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING))),
            @ApiResponse(responseCode = "429", description = "Launch limit of this source exceeded",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING))),
            @ApiResponse(responseCode = "503", description = "Launcher temporarily unavailable",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                            schema = @Schema(type = SCHEMA_TYPE_STRING)))
    })
    @GetMapping("/clone.sh")
    public ResponseEntity<String> cloneBash(
            @Parameter(description = "One-use bootstrap issued by the authorization API")
            @RequestParam(name = BOOTSTRAP_PARAMETER, required = false) String bootstrapCode,
            HttpServletRequest request) {
        return serve(request, bootstrapCode, true);
    }

    private ResponseEntity<String> serve(HttpServletRequest request, String bootstrapCode, boolean bash) {
        String source = sources.resolve(request);
        try {
            limiter.acquire(source);
        } catch (TeacherGitExchangeRateLimitedException limited) {
            return text(HttpStatus.TOO_MANY_REQUESTS,
                    RATE_LIMITED.formatted(limited.getRetryAfterSeconds()),
                    String.valueOf(limited.getRetryAfterSeconds()));
        }
        String code = singleBootstrapCode(request, bootstrapCode);
        if (code == null) {
            return text(HttpStatus.NOT_FOUND, INVALID_SCRIPT, null);
        }
        try {
            String baseUrl = TeacherGitExternalBaseUrl.require(properties.baseUrl());
            TeacherGitCloneCommandFactory factory = commandFactory.getIfAvailable();
            if (factory == null) {
                return text(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, null);
            }
            IssuedTeacherGitBootstrap issued = service.resolveLiveBootstrap(code);
            String cloneUrl = baseUrl + privatePath + CLONE_SUFFIX.formatted(issued.challengeId());
            String exchangeUrl = baseUrl + privatePath + EXCHANGE_SUFFIX;
            TeacherGitCloneCommandInput input = new TeacherGitCloneCommandInput(code, exchangeUrl, cloneUrl,
                    issued.repositorySlug(), issued.expiresAt());
            String script = bash ? factory.buildBashScript(input) : factory.build(input);
            return text(HttpStatus.OK, script, null);
        } catch (TeacherGitBootstrapInvalidException unusable) {
            return text(HttpStatus.NOT_FOUND, INVALID_SCRIPT, null);
        } catch (RuntimeException unavailable) {
            return text(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, null);
        }
    }

    private static String singleBootstrapCode(HttpServletRequest request, String bootstrapCode) {
        String[] values = request.getParameterValues(BOOTSTRAP_PARAMETER);
        if (values == null || values.length != 1 || bootstrapCode == null || bootstrapCode.isBlank()
                || bootstrapCode.length() > MAX_BOOTSTRAP_LENGTH) {
            return null;
        }
        return bootstrapCode;
    }

    private static ResponseEntity<String> text(HttpStatus status, String body, String retryAfter) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .contentType(TEXT_UTF8)
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", NOSNIFF);
        if (retryAfter != null) {
            builder.header(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return builder.body(body);
    }
}

package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitChallengeIdRequiredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeAttemptLimiter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSourceResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapExchangeRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapExchangeResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Exchanges the one-use bootstrap for the long-lived device credential. This is
 * the only teacher Git route that does not read a gateway user identity: the
 * bootstrap itself is the proof, the route is reachable only through the
 * gateway and every attempt is rate limited.
 */
@Tag(name = "Teacher local Git", description = "Device credentials to clone and push a challenge template from a PC")
@RestController
@RequestMapping("${app.api.private-path}/git-local/bootstrap/exchange")
public class TeacherGitBootstrapExchangeController {

    /** Credential use cases. */
    private final TeacherGitCredentialService service;

    /** Bounded attempt protection. */
    private final TeacherGitExchangeAttemptLimiter limiter;

    /** Works out the source of the attempt. */
    private final TeacherGitSourceResolver sources;

    /**
     * Creates the controller.
     * @param credentialService credential use cases
     * @param attemptLimiter bounded attempt protection
     * @param sourceResolver source resolver
     */
    public TeacherGitBootstrapExchangeController(TeacherGitCredentialService credentialService,
            TeacherGitExchangeAttemptLimiter attemptLimiter, TeacherGitSourceResolver sourceResolver) {
        this.service = credentialService;
        this.limiter = attemptLimiter;
        this.sources = sourceResolver;
    }

    /**
     * Exchanges a one-use bootstrap for the device credential.
     * @param request the one-use bootstrap and its optional challenge binding
     * @param accept the requested representation
     * @param httpRequest the HTTP request, to resolve its source
     * @return the created authorization and the bearer, shown only once
     */
    @Operation(summary = "Exchange the one-use bootstrap for the device credential",
            description = "No gateway user identity is required: the bootstrap is the proof. The answer carries the "
                    + "reusable credential only once, is never cached, and every attempt is rate limited. "
                    + "Accept: text/plain returns the raw bearer and requires challenge_id.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The exchanged credential as JSON, or only the raw bearer",
                    content = {
                            @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                                    schema = @Schema(implementation = TeacherGitBootstrapExchangeResponse.class)),
                            @Content(mediaType = MediaType.TEXT_PLAIN_VALUE,
                                    schema = @Schema(type = "string"))
                    }),
            @ApiResponse(responseCode = "400", description = "Malformed request or missing challenge_id",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Unusable bootstrap",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "406", description = "No supported representation is acceptable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "429", description = "Attempt limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public ResponseEntity<?> exchange(@Valid @RequestBody TeacherGitBootstrapExchangeRequest request,
            @RequestHeader(name = HttpHeaders.ACCEPT, required = false) String accept,
            HttpServletRequest httpRequest) throws HttpMediaTypeNotAcceptableException {
        String source = sources.resolve(httpRequest);
        limiter.acquire(source);
        boolean plainText = wantsPlainText(accept);
        if (plainText && request.challengeId() == null) {
            throw new TeacherGitChallengeIdRequiredException();
        }
        TeacherGitBootstrapExchange exchange = service.exchange(request.bootstrapCode(), request.challengeId());
        if (plainText) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.TEXT_PLAIN)
                    .body(exchange.bearerToken());
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new TeacherGitBootstrapExchangeResponse(exchange.authorizationId(), exchange.challengeId(),
                        exchange.bearerToken(), exchange.expiresAt()));
    }

    /**
     * Resolves whether the request explicitly accepts the raw bearer. An absent
     * header, a wildcard or JSON stays on the unchanged JSON answer.
     * @param accept the Accept header, when present
     * @return true only when text/plain is acceptable
     * @throws HttpMediaTypeNotAcceptableException when no supported representation
     *         is acceptable
     */
    private static boolean wantsPlainText(String accept) throws HttpMediaTypeNotAcceptableException {
        if (accept == null || accept.isBlank()) {
            return false;
        }
        List<MediaType> accepted = parseAccept(accept);
        double textQuality = bestTextQuality(accepted);
        double jsonQuality = bestJsonQuality(accepted);
        if (textQuality > 0 && textQuality > jsonQuality) {
            return true;
        }
        if (jsonQuality > 0) {
            return false;
        }
        if (textQuality > 0) {
            return true;
        }
        throw new HttpMediaTypeNotAcceptableException("The requested representation is not available.");
    }

    /**
     * Parses the Accept header into media types.
     * @param accept the Accept header
     * @return the accepted media types
     * @throws HttpMediaTypeNotAcceptableException when the header is malformed
     */
    private static List<MediaType> parseAccept(String accept) throws HttpMediaTypeNotAcceptableException {
        try {
            return MediaType.parseMediaTypes(accept);
        } catch (InvalidMediaTypeException exception) {
            HttpMediaTypeNotAcceptableException failure =
                    new HttpMediaTypeNotAcceptableException("Malformed Accept header");
            failure.initCause(exception);
            throw failure;
        }
    }

    /**
     * Finds the best quality of the exact text/plain representation.
     * @param accepted the accepted media types
     * @return the quality, or -1 when text/plain is not accepted
     */
    private static double bestTextQuality(List<MediaType> accepted) {
        double best = -1;
        for (MediaType mediaType : accepted) {
            if ("text".equals(mediaType.getType()) && "plain".equals(mediaType.getSubtype())) {
                best = Math.max(best, mediaType.getQualityValue());
            }
        }
        return best;
    }

    /**
     * Finds the JSON quality, honoring HTTP specificity so an explicit refusal
     * is never revived by a broader wildcard.
     * @param accepted the accepted media types
     * @return the quality, or -1 when JSON is not mentioned
     */
    private static double bestJsonQuality(List<MediaType> accepted) {
        double exact = -1;
        double typeWildcard = -1;
        double anyWildcard = -1;
        for (MediaType mediaType : accepted) {
            double quality = mediaType.getQualityValue();
            if (mediaType.isWildcardType() && mediaType.isWildcardSubtype()) {
                anyWildcard = Math.max(anyWildcard, quality);
            } else if ("application".equals(mediaType.getType())
                    && "json".equals(mediaType.getSubtype())) {
                exact = Math.max(exact, quality);
            } else if ("application".equals(mediaType.getType()) && mediaType.isWildcardSubtype()) {
                typeWildcard = Math.max(typeWildcard, quality);
            }
        }
        if (exact >= 0) {
            return exact;
        }
        if (typeWildcard >= 0) {
            return typeWildcard;
        }
        return anyWildcard;
    }
}

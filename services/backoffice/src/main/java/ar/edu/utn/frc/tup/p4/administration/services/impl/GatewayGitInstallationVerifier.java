package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Set;

/**
 * Verifies a GitHub App installation through Practical Challenges, always via
 * the Gateway and with this service's own token. The call carries only the
 * installation id; no state, actor identity or GitHub credential crosses the
 * boundary. Every failure is translated into a stable safe code.
 */
@SuppressWarnings("PMD.GodClass")
public class GatewayGitInstallationVerifier implements GitInstallationVerifier {

    /** Audience of the token: the Practical Challenges service id. */
    public static final String TARGET_AUDIENCE = "practical-challenge-service";

    /** Scope that enables installation verification. */
    public static final String VERIFY_SCOPE = "practical-challenge.github.installation.verify";

    /** Gateway route of the verification operation; the id is the only input. */
    static final String VERIFY_PATH = "/api/practical-challenge/internal/github/app-installations/{installationId}";

    /** Stable code for a malformed installation id. */
    static final String CODE_INVALID_ID = "installation_id_invalid";

    /** Stable code for an installation that does not belong to the App. */
    static final String CODE_NOT_FOUND = "installation_not_found_for_app";

    /** Stable code for a target that is not an organization. */
    static final String CODE_NOT_ORGANIZATION = "installation_target_not_organization";

    /** Stable code for a malformed or inconsistent verification response. */
    static final String CODE_RESPONSE_INVALID = "github_installation_response_invalid";

    /** Stable code for a GitHub App authentication failure upstream. */
    static final String CODE_APP_AUTH_FAILED = "github_app_authentication_failed";

    /** Stable code for an upstream GitHub rate limit. */
    static final String CODE_RATE_LIMITED = "github_rate_limited";

    /** Stable code for an upstream GitHub outage. */
    static final String CODE_UNAVAILABLE = "github_unavailable";

    /** Stable code for a service token or scope/audience misconfiguration. */
    static final String CODE_SERVICE_AUTH_FAILED = "verification_service_auth_failed";

    /** Safe detail for a malformed installation id. */
    private static final String DETAIL_INVALID_ID = "The installation id is not valid.";

    /** Safe detail for an installation that does not belong to the App. */
    private static final String DETAIL_NOT_FOUND =
            "No installation of this GitHub App was found for that id.";

    /** Safe detail for a target that is not an organization. */
    private static final String DETAIL_NOT_ORGANIZATION =
            "The installation does not target an organization.";

    /** Safe detail for a malformed or inconsistent verification response. */
    private static final String DETAIL_RESPONSE_INVALID =
            "The installation verification response is not valid.";

    /** Safe detail for a GitHub App authentication failure upstream. */
    private static final String DETAIL_APP_AUTH_FAILED =
            "The GitHub App could not be authenticated against GitHub.";

    /** Safe detail for an upstream GitHub rate limit. */
    private static final String DETAIL_RATE_LIMITED =
            "GitHub temporarily rate limited the verification requests.";

    /** Safe detail for an upstream GitHub outage. */
    private static final String DETAIL_UNAVAILABLE =
            "The installation verification service is unavailable right now.";

    /** Safe detail for a service token or scope/audience misconfiguration. */
    private static final String DETAIL_SERVICE_AUTH_FAILED =
            "This service could not authenticate against the installation verifier.";

    /** Only this target type can configure an organization based installation. */
    private static final String ORGANIZATION_TARGET = "Organization";

    /** Smallest accepted installation id. */
    private static final long MIN_INSTALLATION_ID = 1L;

    /** Problem field that carries the stable upstream code. */
    private static final String CODE_FIELD = "code";

    /** Wire field of the installation id. */
    private static final String INSTALLATION_ID_FIELD = "installation_id";

    /** Wire field of the organization login. */
    private static final String ORGANIZATION_FIELD = "organization";

    /** Wire field of the target type. */
    private static final String TARGET_TYPE_FIELD = "target_type";

    /** Upstream codes that may be preserved after mapping to safe details. */
    private static final Set<String> UPSTREAM_CODES =
            Set.of(CODE_RESPONSE_INVALID, CODE_APP_AUTH_FAILED, CODE_RATE_LIMITED, CODE_UNAVAILABLE);

    /** Parses the verification body and the stable code of an upstream problem. */
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Logs service authorization diagnostics without raw upstream data. */
    private static final Logger LOG = LoggerFactory.getLogger(GatewayGitInstallationVerifier.class);

    /** Client pointed at the Gateway, with trace propagation and service token. */
    private final RestClient http;

    /**
     * Creates the verifier.
     *
     * @param paramHttp client pointed at the Gateway
     */
    public GatewayGitInstallationVerifier(RestClient paramHttp) {
        this.http = paramHttp;
    }

    /**
     * Verifies the installation id through Practical Challenges.
     *
     * @param installationId positive GitHub installation id
     * @return the canonical verified installation
     */
    @Override
    @SuppressWarnings("PMD.PreserveStackTrace")
    public VerifiedGitInstallationDto verify(long installationId) {
        if (installationId < MIN_INSTALLATION_ID) {
            throw terminal(HttpStatus.BAD_REQUEST, CODE_INVALID_ID, DETAIL_INVALID_ID);
        }
        byte[] body;
        try {
            body = http.get()
                    .uri(VERIFY_PATH, installationId)
                    .retrieve()
                    .body(byte[].class);
        } catch (ServiceTokenException authFailure) {
            LOG.error("Could not obtain a service token for scope {} and audience {}: {}",
                    VERIFY_SCOPE, TARGET_AUDIENCE, authFailure.getClass().getSimpleName());
            throw failure(HttpStatus.BAD_GATEWAY, CODE_SERVICE_AUTH_FAILED,
                    DETAIL_SERVICE_AUTH_FAILED, true, null);
        } catch (RestClientResponseException rejected) {
            throw translate(rejected);
        } catch (ResourceAccessException unreachable) {
            throw unavailable();
        } catch (RestClientException malformed) {
            throw invalidResponse();
        }
        return verifiedInstallation(body, installationId);
    }

    private VerifiedGitInstallationDto verifiedInstallation(byte[] body, long requestedId) {
        JsonNode root = readTree(body);
        if (root == null || !root.has(INSTALLATION_ID_FIELD) || !root.has(ORGANIZATION_FIELD)
                || !root.has(TARGET_TYPE_FIELD)) {
            throw invalidResponse();
        }
        JsonNode rawId = root.get(INSTALLATION_ID_FIELD);
        if (!rawId.isIntegralNumber() || !rawId.canConvertToLong() || rawId.longValue() != requestedId) {
            throw invalidResponse();
        }
        JsonNode rawOrganization = root.get(ORGANIZATION_FIELD);
        if (!rawOrganization.isTextual()) {
            throw invalidResponse();
        }
        String organization = rawOrganization.textValue();
        if (!StringUtils.hasText(organization)) {
            throw invalidResponse();
        }
        String canonicalOrganization = organization.trim();
        if (canonicalOrganization.length() > GitIntegration.ORGANIZATION_MAX_LENGTH) {
            throw invalidResponse();
        }
        JsonNode rawTargetType = root.get(TARGET_TYPE_FIELD);
        if (!rawTargetType.isTextual()) {
            throw invalidResponse();
        }
        String targetType = rawTargetType.textValue();
        if (!ORGANIZATION_TARGET.equals(targetType)) {
            throw terminal(HttpStatus.UNPROCESSABLE_ENTITY, CODE_NOT_ORGANIZATION, DETAIL_NOT_ORGANIZATION);
        }
        return new VerifiedGitInstallationDto(requestedId, canonicalOrganization, targetType);
    }

    @SuppressWarnings("PMD.PreserveStackTrace")
    private JsonNode readTree(byte[] body) {
        if (body == null || body.length == 0) {
            throw invalidResponse();
        }
        try {
            return JSON.readTree(body);
        } catch (IOException invalid) {
            throw invalidResponse();
        }
    }

    private GitInstallationVerificationException translate(RestClientResponseException rejected) {
        int status = rejected.getStatusCode().value();
        if (status == HttpStatus.BAD_REQUEST.value()) {
            return terminal(HttpStatus.BAD_REQUEST, CODE_INVALID_ID, DETAIL_INVALID_ID);
        }
        if (status == HttpStatus.NOT_FOUND.value()) {
            return terminal(HttpStatus.NOT_FOUND, CODE_NOT_FOUND, DETAIL_NOT_FOUND);
        }
        if (status == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
            return terminal(HttpStatus.UNPROCESSABLE_ENTITY, CODE_NOT_ORGANIZATION, DETAIL_NOT_ORGANIZATION);
        }
        if (status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value()) {
            LOG.error("Verification gateway answered {} for scope {} and audience {}",
                    status, VERIFY_SCOPE, TARGET_AUDIENCE);
            return failure(HttpStatus.BAD_GATEWAY, CODE_SERVICE_AUTH_FAILED,
                    DETAIL_SERVICE_AUTH_FAILED, true, null);
        }
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_RATE_LIMITED,
                    DETAIL_RATE_LIMITED, true, retryAfter(rejected));
        }
        if (status == HttpStatus.BAD_GATEWAY.value()) {
            return invalidResponse();
        }
        if (rejected.getStatusCode().is5xxServerError()) {
            return translateServerFailure(rejected);
        }
        return invalidResponse();
    }

    private GitInstallationVerificationException translateServerFailure(
            RestClientResponseException rejected) {
        String upstream = upstreamCode(rejected);
        if (CODE_APP_AUTH_FAILED.equals(upstream)) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_APP_AUTH_FAILED,
                    DETAIL_APP_AUTH_FAILED, true, null);
        }
        if (CODE_RATE_LIMITED.equals(upstream)) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_RATE_LIMITED,
                    DETAIL_RATE_LIMITED, true, retryAfter(rejected));
        }
        if (CODE_RESPONSE_INVALID.equals(upstream)) {
            return invalidResponse();
        }
        return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_UNAVAILABLE, DETAIL_UNAVAILABLE, true, null);
    }

    private String upstreamCode(RestClientResponseException rejected) {
        try {
            JsonNode problem = JSON.readTree(rejected.getResponseBodyAsString());
            JsonNode code = problem == null ? null : problem.get(CODE_FIELD);
            return code != null && code.isTextual() && UPSTREAM_CODES.contains(code.textValue())
                    ? code.textValue() : null;
        } catch (IOException invalid) {
            return null;
        }
    }

    private String retryAfter(RestClientResponseException rejected) {
        HttpHeaders headers = rejected.getResponseHeaders();
        String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        return isRetryAfter(trimmed) ? trimmed : null;
    }

    private boolean isRetryAfter(String value) {
        return isNonNegativeSeconds(value) || isRfc1123Date(value);
    }

    private boolean isNonNegativeSeconds(String value) {
        try {
            return Long.parseLong(value) >= 0;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    private boolean isRfc1123Date(String value) {
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME) != null;
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    private GitInstallationVerificationException terminal(
            HttpStatus paramStatus, String paramCode, String paramDetail) {
        return failure(paramStatus, paramCode, paramDetail, false, null);
    }

    private GitInstallationVerificationException invalidResponse() {
        return failure(HttpStatus.BAD_GATEWAY, CODE_RESPONSE_INVALID, DETAIL_RESPONSE_INVALID, true, null);
    }

    private GitInstallationVerificationException unavailable() {
        return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_UNAVAILABLE, DETAIL_UNAVAILABLE, true, null);
    }

    private GitInstallationVerificationException failure(HttpStatus paramStatus, String paramCode,
            String paramDetail, boolean paramRetryable, String paramRetryAfter) {
        return new GitInstallationVerificationException(
                paramStatus, paramCode, paramDetail, paramRetryable, paramRetryAfter);
    }
}

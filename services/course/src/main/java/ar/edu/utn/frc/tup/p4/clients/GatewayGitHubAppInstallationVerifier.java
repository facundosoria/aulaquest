package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Verifies a GitHub App installation through Practical Challenges via the gateway.
 */
@SuppressWarnings("PMD.GodClass")
@Component
public class GatewayGitHubAppInstallationVerifier implements GitHubAppInstallationVerifier {

    /** Audience of the token: the Practical Challenges serviceId. */
    static final String TARGET_AUDIENCE = "practical-challenge-service";

    /** Scope of the catalog that enables installation verification. */
    static final String VERIFY_SCOPE = "practical-challenge.github.installation.verify";

    /** Gateway route of the verification operation. */
    static final String VERIFY_PATH = "/api/practical-challenge/internal/github/app-installations/"
            + "{installationId}?organization_id={organizationId}";

    /** Stable code for a malformed installation id. */
    static final String CODE_INVALID_ID = "installation_id_invalid";

    /** Stable code when the owning organization is missing. */
    static final String CODE_ORGANIZATION_REQUIRED = "organization_id_required";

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
    private static final String DETAIL_INVALID_ID = "El ID de instalación no es válido.";

    /** Safe detail for an installation that does not belong to the App. */
    private static final String DETAIL_NOT_FOUND =
            "No se encontró una instalación de esta GitHub App para ese ID.";

    /** Safe detail for a target that is not an organization. */
    private static final String DETAIL_NOT_ORGANIZATION =
            "La instalación no pertenece a una organización.";

    /** Safe detail for a malformed or inconsistent verification response. */
    private static final String DETAIL_RESPONSE_INVALID =
            "La respuesta de verificación de la instalación no es válida.";

    /** Safe detail for a GitHub App authentication failure upstream. */
    private static final String DETAIL_APP_AUTH_FAILED =
            "No se pudo autenticar la GitHub App en GitHub.";

    /** Safe detail for an upstream GitHub rate limit. */
    private static final String DETAIL_RATE_LIMITED =
            "GitHub limitó temporalmente las consultas de verificación.";

    /** Safe detail for an upstream GitHub outage. */
    private static final String DETAIL_UNAVAILABLE =
            "El servicio de verificación no está disponible en este momento.";

    /** Safe detail for a service token or scope/audience misconfiguration. */
    private static final String DETAIL_SERVICE_AUTH_FAILED =
            "No se pudo autenticar este servicio contra el verificador de instalaciones.";

    /** Only this target type can configure an organization based cohort. */
    private static final String ORGANIZATION_TARGET = "Organization";

    /** Smallest accepted signed 64-bit installation id. */
    private static final long MIN_INSTALLATION_ID = 1L;

    /** Header that carries the service token. */
    private static final String AUTHORIZATION = "Authorization";

    /** Prefix of the bearer token. */
    private static final String BEARER_PREFIX = "Bearer ";

    /** Problem field that carries the stable upstream code. */
    private static final String CODE_FIELD = "code";

    /** Wire field of the installation id. */
    private static final String INSTALLATION_ID_FIELD = "installation_id";

    /** Wire field of the organization login. */
    private static final String ORGANIZATION_FIELD = "organization";

    /** Wire field of the target type. */
    private static final String TARGET_TYPE_FIELD = "target_type";

    /** Exact wire fields accepted in a successful verification response. */
    private static final Set<String> WIRE_FIELDS =
            Set.of(INSTALLATION_ID_FIELD, ORGANIZATION_FIELD, TARGET_TYPE_FIELD);

    /** Upstream codes that may be preserved after mapping to safe details. */
    private static final Set<String> UPSTREAM_CODES =
            Set.of(CODE_RESPONSE_INVALID, CODE_APP_AUTH_FAILED, CODE_RATE_LIMITED, CODE_UNAVAILABLE);

    /** Parses only the stable code of an upstream problem document. */
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Logs service authorization diagnostics without raw upstream data. */
    private static final Logger LOG = LoggerFactory.getLogger(GatewayGitHubAppInstallationVerifier.class);

    /** Client pointed at the gateway, with trace propagation. */
    private final RestClient http;

    /** Service token provider with cache. */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokenProvider;

    /**
     * Creates the verifier.
     *
     * @param gatewayRestClient client whose base URL is the gateway
     * @param serviceTokenProvider provider of this service's token
     */
    public GatewayGitHubAppInstallationVerifier(RestClient gatewayRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokenProvider) {
        this.http = gatewayRestClient;
        this.tokenProvider = serviceTokenProvider;
    }

    /**
     * Verifies the installation id through Practical Challenges.
     *
     * @param installationId positive signed 64-bit installation id
     * @param organizationId persisted organization that owns the cohort flow
     * @return canonical verified installation
     */
    @Override
    public VerifiedGitHubAppInstallationDto verify(long installationId, UUID organizationId) {
        if (installationId < MIN_INSTALLATION_ID) {
            throw new GitHubAppInstallationVerificationException(
                    HttpStatus.BAD_REQUEST, CODE_INVALID_ID, DETAIL_INVALID_ID, false);
        }
        if (organizationId == null) {
            throw new GitHubAppInstallationVerificationException(
                    HttpStatus.NOT_FOUND, CODE_ORGANIZATION_REQUIRED, "organization_id is required", false);
        }
        String token = serviceToken(organizationId);
        byte[] body;
        try {
            body = http.get()
                    .uri(VERIFY_PATH, installationId, organizationId)
                    .header(AUTHORIZATION, BEARER_PREFIX + token)
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientResponseException rejected) {
            throw translate(rejected);
        } catch (ResourceAccessException unreachable) {
            throw unavailable(unreachable);
        } catch (RuntimeException malformed) {
            throw invalidResponse(malformed);
        }
        return verifiedInstallation(readBody(body), installationId);
    }

    private Map<?, ?> readBody(byte[] body) {
        if (body == null || body.length == 0) {
            throw invalidResponse(null);
        }
        try {
            return JSON.readValue(body, Map.class);
        } catch (IOException invalid) {
            throw invalidResponse(invalid);
        }
    }

    private String serviceToken(UUID organizationId) {
        try {
            return tokenProvider.token(TARGET_AUDIENCE, List.of(VERIFY_SCOPE), null, organizationId);
        } catch (RestClientException | IllegalStateException
                | ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException failure) {
            LOG.error("Could not obtain a service token for scope {} and audience {}: {}",
                    VERIFY_SCOPE, TARGET_AUDIENCE, failure.getClass().getSimpleName());
            throw new GitHubAppInstallationVerificationException(HttpStatus.BAD_GATEWAY,
                    CODE_SERVICE_AUTH_FAILED, DETAIL_SERVICE_AUTH_FAILED, true, null, failure);
        }
    }

    private GitHubAppInstallationVerificationException translate(RestClientResponseException rejected) {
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
            LOG.error("Verification gateway answered {} for scope {} and audience {} to course-service",
                    status, VERIFY_SCOPE, TARGET_AUDIENCE);
            return failure(HttpStatus.BAD_GATEWAY, CODE_SERVICE_AUTH_FAILED,
                    DETAIL_SERVICE_AUTH_FAILED, true, null, rejected);
        }
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_RATE_LIMITED,
                    DETAIL_RATE_LIMITED, true, retryAfter(rejected), rejected);
        }
        if (status == HttpStatus.BAD_GATEWAY.value()) {
            return invalidResponse(rejected);
        }
        if (rejected.getStatusCode().is5xxServerError()) {
            return translateServerFailure(rejected);
        }
        return invalidResponse(rejected);
    }

    private GitHubAppInstallationVerificationException translateServerFailure(
            RestClientResponseException rejected) {
        String upstream = upstreamCode(rejected);
        if (CODE_APP_AUTH_FAILED.equals(upstream)) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_APP_AUTH_FAILED,
                    DETAIL_APP_AUTH_FAILED, true, null, rejected);
        }
        if (CODE_RATE_LIMITED.equals(upstream)) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_RATE_LIMITED,
                    DETAIL_RATE_LIMITED, true, retryAfter(rejected), rejected);
        }
        if (CODE_RESPONSE_INVALID.equals(upstream)) {
            return invalidResponse(rejected);
        }
        return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_UNAVAILABLE,
                DETAIL_UNAVAILABLE, true, null, rejected);
    }

    private VerifiedGitHubAppInstallationDto verifiedInstallation(Map<?, ?> body, long requestedId) {
        if (body == null || !WIRE_FIELDS.equals(body.keySet())) {
            throw invalidResponse(null);
        }
        Object rawId = body.get(INSTALLATION_ID_FIELD);
        if (!(rawId instanceof Integer) && !(rawId instanceof Long)) {
            throw invalidResponse(null);
        }
        long installationId = ((Number) rawId).longValue();
        if (installationId != requestedId) {
            throw invalidResponse(null);
        }
        Object rawOrganization = body.get(ORGANIZATION_FIELD);
        if (!(rawOrganization instanceof String organization) || !StringUtils.hasText(organization)
                || organization.trim().length() > CourseIntegration.MAX_ORGANIZATION_NAME_LENGTH) {
            throw invalidResponse(null);
        }
        Object rawTargetType = body.get(TARGET_TYPE_FIELD);
        if (!(rawTargetType instanceof String targetType)) {
            throw invalidResponse(null);
        }
        if (!ORGANIZATION_TARGET.equals(targetType)) {
            throw terminal(HttpStatus.UNPROCESSABLE_ENTITY, CODE_NOT_ORGANIZATION, DETAIL_NOT_ORGANIZATION);
        }
        return new VerifiedGitHubAppInstallationDto(installationId, organization.trim(), targetType);
    }

    private String upstreamCode(RestClientResponseException rejected) {
        try {
            Map<?, ?> problem = JSON.readValue(rejected.getResponseBodyAsString(), Map.class);
            Object code = problem == null ? null : problem.get(CODE_FIELD);
            return code instanceof String text && UPSTREAM_CODES.contains(text) ? text : null;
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

    private GitHubAppInstallationVerificationException terminal(
            HttpStatus paramStatus, String paramCode, String paramDetail) {
        return failure(paramStatus, paramCode, paramDetail, false, null, null);
    }

    private GitHubAppInstallationVerificationException invalidResponse(Throwable cause) {
        return failure(HttpStatus.BAD_GATEWAY, CODE_RESPONSE_INVALID,
                DETAIL_RESPONSE_INVALID, true, null, cause);
    }

    private GitHubAppInstallationVerificationException unavailable(Throwable cause) {
        return failure(HttpStatus.SERVICE_UNAVAILABLE, CODE_UNAVAILABLE,
                DETAIL_UNAVAILABLE, true, null, cause);
    }

    private GitHubAppInstallationVerificationException failure(HttpStatus paramStatus, String paramCode,
            String paramDetail, boolean paramRetryable, String paramRetryAfter, Throwable paramCause) {
        return new GitHubAppInstallationVerificationException(
                paramStatus, paramCode, paramDetail, paramRetryable, paramRetryAfter, paramCause);
    }
}

package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterValidationRequest;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterValidationResponse;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Client for organization-effective COURSE parameter reads and validation. */
@Component
@SuppressWarnings({"PMD.CommentRequired", "PMD.CommentSize"})
public class BackofficeParameterClient {

    private static final Logger LOG = LoggerFactory.getLogger(BackofficeParameterClient.class);
    private static final String TARGET_AUDIENCE = "backoffice-service";
    private static final String PARAMETERS_SCOPE = "backoffice.parameters.read";
    private static final List<String> PARAMETERS_SCOPES = List.of(PARAMETERS_SCOPE);

    private final RestClient http;
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokens;

    /**
     * Creates the Backoffice client.
     *
     * @param gatewayRestClient client routed through the API Gateway
     * @param serviceTokens shared organization-aware service token provider
     */
    @Autowired
    public BackofficeParameterClient(@Qualifier("backofficeRestClient") RestClient gatewayRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokens) {
        http = gatewayRestClient;
        tokens = serviceTokens;
    }

    /**
     * Reads the effective COURSE defaults for an organization.
     *
     * @param organizationId owning organization asserted in the service token
     * @return effective COURSE parameters only
     */
    public List<BackofficeParameterResponse> fetchCourseDefaults(UUID organizationId) {
        try {
            BackofficeParameterResponse[] response = http.get()
                    .uri("/api/backoffice/parameters/course-defaults/effective?organization_id={organizationId}",
                            organizationId)
                    .headers(headers -> headers.putAll(requestHeaders(organizationId)))
                    .retrieve()
                    .body(BackofficeParameterResponse[].class);
            return response == null ? List.of() : List.of(response);
        } catch (HttpClientErrorException exception) {
            throw integrationFailure("Backoffice rejected COURSE parameter read", exception);
        } catch (RestClientException | IllegalStateException exception) {
            throw new BackofficeParameterException(
                    "Backoffice is not available for COURSE parameter read",
                    HttpStatus.SERVICE_UNAVAILABLE, exception);
        }
    }

    /**
     * Reads one effective COURSE parameter for an organization.
     *
     * @param key parameter key
     * @param organizationId owning organization asserted in the service token
     * @return effective parameter value
     */
    public BackofficeParameterResponse fetchCourseDefault(String key, UUID organizationId) {
        return fetchEffectiveParameter(key, organizationId);
    }

    /**
     * Reads one effective parameter for an organization regardless of COURSE or SYSTEM classification.
     *
     * @param key parameter key
     * @param organizationId owning organization asserted in the service token
     * @return effective parameter value
     */
    public BackofficeParameterResponse fetchEffectiveParameter(String key, UUID organizationId) {
        try {
            return http.get()
                    .uri("/api/backoffice/parameters/{key}/effective?organization_id={organizationId}",
                            key, organizationId)
                    .headers(headers -> headers.putAll(requestHeaders(organizationId)))
                    .retrieve()
                    .body(BackofficeParameterResponse.class);
        } catch (HttpClientErrorException exception) {
            throw integrationFailure("Backoffice rejected effective parameter read for " + key, exception);
        } catch (RestClientException | IllegalStateException exception) {
            throw new BackofficeParameterException(
                    "Backoffice is not available for effective parameter read",
                    HttpStatus.SERVICE_UNAVAILABLE, exception);
        }
    }

    /**
     * Validates a candidate cohort override without changing Backoffice state.
     *
     * @param key parameter key
     * @param value candidate value
     * @param organizationId owning organization asserted in the service token and query
     * @return validation outcome
     */
    public BackofficeParameterValidationResponse validate(String key, Object value, UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId is required for parameter validation");
        try {
            return http.post()
                    .uri("/api/backoffice/parameters/{key}/validate?organization_id={organizationId}",
                            key, organizationId)
                    .headers(headers -> headers.putAll(requestHeaders(organizationId)))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new BackofficeParameterValidationRequest(value))
                    .retrieve()
                    .body(BackofficeParameterValidationResponse.class);
        } catch (HttpClientErrorException exception) {
            throw integrationFailure("Backoffice rejected parameter validation for " + key, exception);
        } catch (RestClientException | IllegalStateException exception) {
            throw new BackofficeParameterException(
                    "Backoffice is not available for parameter validation",
                    HttpStatus.SERVICE_UNAVAILABLE, exception);
        }
    }

    private HttpHeaders requestHeaders(UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId is required for COURSE parameter reads");
        HttpHeaders headers = new HttpHeaders();
        try {
            headers.setBearerAuth(tokens.token(TARGET_AUDIENCE, PARAMETERS_SCOPES, null, organizationId));
        } catch (ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException exception) {
            throw new BackofficeParameterException("Backoffice is not available for COURSE parameter read",
                    HttpStatus.SERVICE_UNAVAILABLE, exception);
        }
        headers.set(IdentityHeaders.REQUEST_ID, UUID.randomUUID().toString());
        return headers;
    }

    private BackofficeParameterException integrationFailure(String message,
            HttpClientErrorException exception) {
        HttpStatus status = HttpStatus.resolve(exception.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.BAD_GATEWAY;
        }
        LOG.warn("{}: {}", message, exception.getStatusCode());
        return new BackofficeParameterException(message, status, exception);
    }
}

package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads Motor-owned authoring metadata through the Gateway with this service's
 * own client-credentials token. Identity headers are supplied by the Gateway,
 * never by this client. An unavailable context prevents a new hand-off import.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.motor.verification", name = "mode", havingValue = "http")
public class HttpMotorAuthoringContextClient implements MotorAuthoringContextPort {

    /** Destination bound to the Gateway route and service token. */
    private static final String AUDIENCE = "engine-challenge-service";

    /** Relative Gateway path; no peer address or direct-call fallback exists. */
    private static final String CONTEXT_PATH =
            "/api/engine-challenge/challenges/{challengeId}/practical-authoring-context?organization_id={organizationId}";

    /** Observed Gateway client with bounded timeouts and request-id propagation. */
    private final RestClient http;

    /** Cached client-credentials tokens, keyed by audience and scope. */
    private final ServiceTokenClient tokens;

    /** Registered Motor scope granted to the Practical service client. */
    private final String scope;

    /**
     * Creates the authenticated Gateway adapter.
     * @param gatewayRestClient client pointed exclusively at the Gateway
     * @param tokenClient service token provider
     * @param motorScope registered scope granted to this client for Motor
     */
    public HttpMotorAuthoringContextClient(
            @Qualifier(MotorHttpConfiguration.CLIENT_BEAN) RestClient gatewayRestClient,
            ServiceTokenClient tokenClient,
            @Value("${app.motor.scope:challenges.catalog.read}") String motorScope) {
        this.http = gatewayRestClient;
        this.tokens = tokenClient;
        this.scope = motorScope;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<MotorAuthoringContextResponse> fetch(String challengeId, UUID organizationId) {
        if (organizationId == null) {
            return unavailable(challengeId, "no organization for the call");
        }
        try {
            String token = tokens.token(AUDIENCE, scope, organizationId);
            try {
                return Optional.ofNullable(read(challengeId, organizationId, token));
            } catch (HttpClientErrorException.Unauthorized expiredToken) {
                // Only the idempotent GET is retried, once, with a fresh token.
                tokens.invalidate(AUDIENCE, scope, organizationId);
                return Optional.ofNullable(read(challengeId, organizationId,
                        tokens.token(AUDIENCE, scope, organizationId)));
            }
        } catch (RestClientResponseException response) {
            return unavailable(challengeId, "HTTP " + response.getStatusCode().value());
        } catch (RestClientException | IllegalStateException failure) {
            return unavailable(challengeId, failure.getClass().getSimpleName());
        }
    }

    private Optional<MotorAuthoringContextResponse> unavailable(String challengeId, String reason) {
        // Do not log response bodies, bearer tokens or configured secrets.
        log.warn("Motor authoring context for challenge {} is unavailable through the Gateway: {}", challengeId, reason);
        return Optional.empty();
    }

    private MotorAuthoringContextResponse read(String challengeId, UUID organizationId, String token) {
        return http.get()
                .uri(CONTEXT_PATH, challengeId, organizationId)
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve()
                .body(MotorAuthoringContextResponse.class);
    }
}

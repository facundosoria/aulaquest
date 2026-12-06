package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.TheoreticalChallengeGatewayProperties;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/** Executes authenticated, organization-scoped Tema 04 calls. */
final class TheoreticalGatewayCalls {
    /** Gateway client with configured deadlines. */
    private final RestClient client;
    /** Service credentials for Tema 04. */
    private final GatewayServiceTokenProvider tokens;
    /** Gateway route and audience settings. */
    private final TheoreticalChallengeGatewayProperties settings;

    TheoreticalGatewayCalls(RestClient gatewayClient, GatewayServiceTokenProvider tokenProvider,
            TheoreticalChallengeGatewayProperties gatewaySettings) {
        client = gatewayClient;
        tokens = tokenProvider;
        settings = gatewaySettings;
    }

    /** Route of a call, the organization it acts for and its path variable.
     * @param path route template
     * @param organizationId organization the call acts for
     * @param id path variable, null when the route has none
     * @param tokenScope service-token scope, null for the default scope
     */
    record Scope(String path, UUID organizationId, Object id, String tokenScope) {
        Scope(String route, UUID organization, Object variable) {
            this(route, organization, variable, null);
        }

        private Object[] variables() {
            return id == null ? TheoreticalChallengeUri.variables(organizationId)
                    : TheoreticalChallengeUri.variables(organizationId, id);
        }
    }

    /** Gets the Gateway route settings.
     * @return the settings
     */
    TheoreticalChallengeGatewayProperties routes() {
        return settings;
    }

    /** Gets and decodes a scoped route.
     * @param scope route and organization
     * @param type body type
     * @param <T> body type
     * @return the decoded body, may be null
     */
    <T> T get(Scope scope, Class<T> type) {
        return client.get()
                .uri(TheoreticalChallengeUri.template(scope.path()), scope.variables())
                .header(HttpHeaders.AUTHORIZATION, authorization(scope.organizationId(), scope.tokenScope()))
                .retrieve()
                .body(type);
    }

    /** Gets a scoped route discarding the body.
     * @param scope route and organization
     */
    void probe(Scope scope) {
        client.get()
                .uri(TheoreticalChallengeUri.template(scope.path()), scope.variables())
                .header(HttpHeaders.AUTHORIZATION, authorization(scope.organizationId(), scope.tokenScope()))
                .retrieve()
                .toBodilessEntity();
    }

    /** Posts a JSON body to a scoped route.
     * @param scope route and organization
     * @param body request body
     * @param type response type
     * @param <T> response type
     * @return the decoded response entity
     */
    <T> ResponseEntity<T> post(Scope scope, Object body, Class<T> type) {
        return client.post()
                .uri(TheoreticalChallengeUri.template(scope.path()), scope.variables())
                .header(HttpHeaders.AUTHORIZATION, authorization(scope.organizationId(), scope.tokenScope()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toEntity(type);
    }

    /** Requires a configured route.
     * @param path configured route
     * @return the same route
     */
    static String required(String path) {
        if (!StringUtils.hasText(path)) {
            throw TheoreticalGatewayFailures.unavailable("Tema 04 Gateway route is not configured", null);
        }
        return path;
    }

    private String authorization(UUID organizationId, String tokenScope) {
        String scope = tokenScope == null ? settings.scope() : tokenScope;
        String token = organizationId == null ? tokens.tokenFor(settings.serviceId(), scope)
                : tokens.tokenFor(settings.serviceId(), scope, organizationId);
        return "Bearer " + token;
    }
}

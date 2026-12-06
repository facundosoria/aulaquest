package ar.edu.utn.frc.tup.p4.common.integration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/**
 * Sends the Backoffice service token of one scope, asserting the organization of
 * the request. The Gateway rejects a service token without organization on a
 * tenant route, so this interceptor takes the organization from the
 * {@code organization_id} query parameter the call already carries and asks the
 * identity service for a token that asserts it. Without that parameter the call
 * goes out with a plain token, as {@link ServiceTokenInterceptor} does.
 */
@Slf4j
public final class OrganizationServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    /** Query parameter that carries the organization of the call. */
    static final String ORGANIZATION_PARAMETER = "organization_id";

    /** Source of the cached client_credentials tokens. */
    private final ServiceTokenProvider tokenProvider;

    /** Service the token is issued for, e.g. course-service. */
    private final String audience;

    /** Operation the token allows. */
    private final String scope;

    /**
     * Creates the interceptor for one peer and one scope.
     *
     * @param provider source of the cached tokens
     * @param peer service the token is issued for
     * @param tokenScope operation the token allows
     */
    public OrganizationServiceTokenInterceptor(ServiceTokenProvider provider, String peer, String tokenScope) {
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
        this.audience = Objects.requireNonNull(peer, "peer must not be null");
        this.scope = Objects.requireNonNull(tokenScope, "scope must not be null");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        UUID organization = organizationOf(request);
        request.getHeaders().setBearerAuth(tokenFor(organization));
        ClientHttpResponse response = execution.execute(request, body);
        if (!HttpStatus.UNAUTHORIZED.isSameCodeAs(response.getStatusCode())) {
            return response;
        }
        response.close();
        log.info("Peer {} rejected the service token for {}; requesting a new one once", audience, scope);
        invalidate(organization);
        request.getHeaders().setBearerAuth(tokenFor(organization));
        return execution.execute(request, body);
    }

    // The organization of the call, or null when the query carries none or an
    // invalid one. A malformed value is not an organization assertion: the
    // call goes with the plain token and the Gateway decides, as before this
    // change. The membership adapter only sends canonical UUIDs, so this
    // fallback is not reachable from it today.
    private static UUID organizationOf(HttpRequest request) {
        String raw = UriComponentsBuilder.fromUri(request.getURI()).build()
                .getQueryParams().getFirst(ORGANIZATION_PARAMETER);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    private String tokenFor(UUID organization) {
        return organization == null
                ? tokenProvider.tokenFor(audience, scope)
                : tokenProvider.tokenForOrganization(audience, scope, organization);
    }

    private void invalidate(UUID organization) {
        if (organization == null) {
            tokenProvider.invalidate(audience, scope);
        } else {
            tokenProvider.invalidateForOrganization(audience, scope, organization);
        }
    }
}

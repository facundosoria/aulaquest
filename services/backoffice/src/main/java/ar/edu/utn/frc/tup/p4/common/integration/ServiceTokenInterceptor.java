package ar.edu.utn.frc.tup.p4.common.integration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.util.Objects;
import java.util.function.Function;

/**
 * Sends the Backoffice's own service token as Bearer. When the peer answers
 * 401 the token expired: it requests a new one once and never loops. The
 * scope may depend on the request, for peers that check one per route group.
 */
@Slf4j
public final class ServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    /** Message of a call for which no scope was resolved. */
    static final String MISSING_SCOPE_MESSAGE = "No service token scope was resolved for the call to ";

    /** Temporary header consumed into a signed actor claim when enabled. */
    private static final String DELEGATED_USER_HEADER = "X-Delegated-User";

    /** Source of the cached client_credentials tokens. */
    private final ServiceTokenProvider tokenProvider;

    /** Service the token is issued for, e.g. llm-service. */
    private final String audience;

    /** Operation the token allows, chosen for each request. */
    private final Function<HttpRequest, String> scopeResolver;

    /** Whether the actor marker becomes a signed claim instead of an outbound header. */
    private final boolean onBehalfOfEnabled;

    /**
     * Creates the interceptor for a peer that checks a single scope.
     *
     * @param provider source of the cached tokens
     * @param peer service the token is issued for
     * @param scope operation the token allows
     */
    public ServiceTokenInterceptor(ServiceTokenProvider provider, String peer, String scope) {
        this(provider, peer, request -> scope);
    }

    /**
     * Creates the interceptor for a peer that checks one scope per route.
     *
     * @param provider source of the cached tokens
     * @param peer service the token is issued for
     * @param resolver picks the scope of each request
     */
    public ServiceTokenInterceptor(ServiceTokenProvider provider, String peer,
            Function<HttpRequest, String> resolver) {
        this(provider, peer, resolver, false);
    }

    /**
     * Creates an interceptor that can sign a delegated actor in the token.
     *
     * @param provider source of the cached tokens
     * @param peer service the token is issued for
     * @param resolver picks the scope of each request
     * @param delegatedActorClaimEnabled whether to sign the delegated actor
     */
    public ServiceTokenInterceptor(ServiceTokenProvider provider, String peer,
            Function<HttpRequest, String> resolver, boolean delegatedActorClaimEnabled) {
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
        this.audience = Objects.requireNonNull(peer, "peer must not be null");
        this.scopeResolver = Objects.requireNonNull(resolver, "resolver must not be null");
        this.onBehalfOfEnabled = delegatedActorClaimEnabled;
    }

    /**
     * {@inheritDoc}
     *
     * @throws ServiceTokenException 502 when no scope is resolved for the call,
     *         a configuration error that must not reach the peer
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String scope = scopeResolver.apply(request);
        if (!StringUtils.hasText(scope)) {
            throw new ServiceTokenException(HttpStatus.BAD_GATEWAY, MISSING_SCOPE_MESSAGE + audience, null);
        }
        String onBehalfOf = delegatedActor(request);
        request.getHeaders().setBearerAuth(tokenFor(scope, onBehalfOf));
        ClientHttpResponse response = execution.execute(request, body);
        if (!HttpStatus.UNAUTHORIZED.isSameCodeAs(response.getStatusCode())) {
            return response;
        }
        response.close();
        log.info("Peer {} rejected the service token for {}; requesting a new one once", audience, scope);
        invalidate(scope, onBehalfOf);
        request.getHeaders().setBearerAuth(tokenFor(scope, onBehalfOf));
        return execution.execute(request, body);
    }

    private String delegatedActor(HttpRequest request) {
        if (!onBehalfOfEnabled) {
            return null;
        }
        String actor = request.getHeaders().getFirst(DELEGATED_USER_HEADER);
        request.getHeaders().remove(DELEGATED_USER_HEADER);
        return StringUtils.hasText(actor) ? actor.trim() : null;
    }

    private String tokenFor(String scope, String onBehalfOf) {
        return onBehalfOfEnabled
                ? tokenProvider.tokenFor(audience, scope, onBehalfOf)
                : tokenProvider.tokenFor(audience, scope);
    }

    private void invalidate(String scope, String onBehalfOf) {
        if (onBehalfOfEnabled) {
            tokenProvider.invalidate(audience, scope, onBehalfOf);
        } else {
            tokenProvider.invalidate(audience, scope);
        }
    }
}

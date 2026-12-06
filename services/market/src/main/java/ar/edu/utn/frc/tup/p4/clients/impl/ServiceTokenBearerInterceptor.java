package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Sends {@code Authorization: Bearer <token>} with the service token of ONE
 * destination (audience, scopes) and ONE organization, so callers never see
 * tokens (US-5202 T02, design AD10).
 *
 * <p>The token comes from the shared provider of the authz starter, whose cache
 * is keyed by (audience, scopes, on_behalf_of, organization_id): a token is
 * never reused across organizations. The organization is the one the call is
 * made for, never a body, a slug or a default: the validated Gateway header of
 * the request being served, or else the organization of the stored row bound
 * with {@code CourseCallOrganization#runAs} by a listener or a job. With
 * neither, the token carries no organization and a tenant route of the peer
 * answers {@code 403 organization-required}.</p>
 *
 * <p>The shared provider has no per-token invalidation, so there is no retry on
 * a {@code 401}: a token the peer refuses is dropped from the cache when it
 * expires (at most {@code exp - 30 s}). Any status is returned untouched. A
 * provider failure is reported as {@link ServiceTokenUnavailableException}
 * without the cause message, which can embed the response body.</p>
 *
 * <p>It MUST be appended LAST in the interceptor chain of the client that
 * calls the peer: nothing after it can replace its header. It MUST NEVER be
 * added to {@code gatewayRestClient} globally: other services would receive
 * this token ({@code 403 invalid-audience}). It has no logger and never
 * prints a header.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class ServiceTokenBearerInterceptor implements ClientHttpRequestInterceptor {

    /**
     * Prefix of the {@code Authorization} header value.
     */
    private static final String BEARER_PREFIX = "Bearer ";

    /**
     * Fixed message of every failure to obtain a token.
     */
    static final String UNAVAILABLE_MESSAGE = "Service token unavailable";

    /**
     * Source of the tokens.
     */
    private final ServiceTokenProvider provider;

    /**
     * Service the token is meant for.
     */
    private final String audience;

    /**
     * Operations the token is allowed to perform.
     */
    private final Collection<String> scopes;

    /**
     * Binds the interceptor to one destination.
     *
     * @param tokenProvider source of the tokens
     * @param tokenAudience service the token is meant for
     * @param tokenScope operation the token is allowed to perform; a comma-separated list asks for several
     *     scopes in one token (LLM needs the purchase and the pool scope on the same client)
     */
    public ServiceTokenBearerInterceptor(ServiceTokenProvider tokenProvider, String tokenAudience,
            String tokenScope) {
        this.provider = tokenProvider;
        this.audience = tokenAudience;
        this.scopes = Arrays.stream(tokenScope.split(",")).map(String::trim).filter(scope -> !scope.isEmpty())
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        request.getHeaders().set(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token());
        return execution.execute(request, body);
    }

    /**
     * Requests the token of the destination for the organization of the call.
     *
     * @return the signed JWT
     * @throws ServiceTokenUnavailableException when no token can be obtained
     */
    private String token() {
        try {
            return provider.token(audience, scopes, null, organization().orElse(null));
        } catch (ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException ex) {
            throw new ServiceTokenUnavailableException(UNAVAILABLE_MESSAGE, ex);
        }
    }

    /**
     * Organization the outgoing call is made for.
     *
     * @return the organization, or empty when the call has none
     * @throws ServiceTokenUnavailableException when the organization is not a UUID
     */
    private static Optional<UUID> organization() {
        return GatewayCourseCohortClient.callerOrganization().map(value -> {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException ex) {
                throw new ServiceTokenUnavailableException(UNAVAILABLE_MESSAGE, ex);
            }
        });
    }
}

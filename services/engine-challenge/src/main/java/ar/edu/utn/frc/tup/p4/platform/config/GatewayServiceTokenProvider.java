package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.platform.config.dto.ServiceTokenRequest;
import ar.edu.utn.frc.tup.p4.platform.config.dto.ServiceTokenResponse;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Obtains and caches service tokens issued by Users through the Gateway. */
@Component
public class GatewayServiceTokenProvider {

    /** Logger instance for token outages that open a backoff window. */
    private static final Logger LOG = LoggerFactory.getLogger(GatewayServiceTokenProvider.class);

    /** OAuth grant required for service-to-service calls. */
    private static final String CLIENT_CREDENTIALS = "client_credentials";

    /** Refreshes a token before its advertised expiration. */
    private static final long REFRESH_SKEW_SECONDS = 30L;

    /** Gateway client used for the token endpoint. */
    private final RestClient gatewayRestClient;

    /** Client id registered by Identity and Users. */
    private final String clientId;

    /** Client secret supplied by the runtime environment. */
    private final String clientSecret;

    /** Public token endpoint exposed by Users. */
    private final String tokenPath;

    /** Time source used to calculate token renewal. */
    private final Clock clock;

    /** Pause after a failed token request before the same destination asks again. */
    private final Duration failureBackoff;

    /** Starter provider that owns organization-aware issuance and caching. */
    private final ServiceTokenProvider platformProvider;

    /** Tokens indexed by destination and scope. */
    private final ConcurrentMap<TokenKey, CachedToken> tokens = new ConcurrentHashMap<>();

    /** Per-destination locks so one slow audience does not block the others. */
    private final ConcurrentMap<TokenKey, Object> keyLocks = new ConcurrentHashMap<>();

    /** End of the backoff of each destination whose last request failed. */
    private final ConcurrentMap<TokenKey, Instant> retryNotBefore = new ConcurrentHashMap<>();

    /**
     * Creates the service-token provider.
     * @param configuredGatewayRestClient Gateway HTTP client
     * @param configuredClientId registered client id
     * @param configuredClientSecret runtime client secret
     * @param configuredTokenPath Users token endpoint through the Gateway
     * @param configuredFailureBackoff pause after a failed token request
     */
    public GatewayServiceTokenProvider(
            RestClient configuredGatewayRestClient,
            @Value("${app.client-id:}") String configuredClientId,
            @Value("${app.client-secret:}") String configuredClientSecret,
            @Value("${app.auth.token-path:/api/users/public/auth/token}") String configuredTokenPath,
            @Value("${app.auth.token-failure-backoff:PT5S}") Duration configuredFailureBackoff) {
        this(configuredGatewayRestClient, configuredClientId, configuredClientSecret,
                configuredTokenPath, configuredFailureBackoff, Clock.systemUTC());
    }

    GatewayServiceTokenProvider(
            RestClient configuredGatewayRestClient,
            String configuredClientId,
            String configuredClientSecret,
            String configuredTokenPath,
            Duration configuredFailureBackoff,
            Clock configuredClock) {
        if (configuredFailureBackoff.isNegative()) {
            throw new IllegalArgumentException(
                    "app.auth.token-failure-backoff must not be negative, came "
                            + configuredFailureBackoff);
        }
        this.gatewayRestClient = configuredGatewayRestClient;
        this.clientId = configuredClientId;
        this.clientSecret = configuredClientSecret;
        this.tokenPath = configuredTokenPath;
        this.failureBackoff = configuredFailureBackoff;
        this.clock = configuredClock;
        this.platformProvider = null;
    }

    /** Creates the runtime adapter around authz-starter's organization-aware provider.
     * @param serviceTokenProviders shared token provider offered by the starter
     * @param configuredGatewayRestClient Gateway HTTP client
     * @param configuredClientId registered client id
     * @param configuredClientSecret runtime client secret
     * @param configuredTokenPath Users token endpoint through the Gateway
     * @param configuredFailureBackoff pause after a failed token request
     * @param configuredClock time source used to calculate token renewal
     */
    // PMD.CommentSize conflicts with the per-parameter javadoc Checkstyle requires.
    @SuppressWarnings("PMD.CommentSize")
    @Autowired
    public GatewayServiceTokenProvider(
            ObjectProvider<ServiceTokenProvider> serviceTokenProviders,
            RestClient configuredGatewayRestClient,
            @Value("${app.client-id:}") String configuredClientId,
            @Value("${app.client-secret:}") String configuredClientSecret,
            @Value("${app.auth.token-path:/api/users/public/auth/token}") String configuredTokenPath,
            @Value("${app.auth.token-failure-backoff:PT5S}") Duration configuredFailureBackoff,
            Clock configuredClock) {
        ServiceTokenProvider provider = serviceTokenProviders.getIfAvailable();
        if (provider == null) {
            if (configuredFailureBackoff.isNegative()) {
                throw new IllegalArgumentException(
                        "app.auth.token-failure-backoff must not be negative, came "
                                + configuredFailureBackoff);
            }
            this.gatewayRestClient = configuredGatewayRestClient;
            this.clientId = configuredClientId;
            this.clientSecret = configuredClientSecret;
            this.tokenPath = configuredTokenPath;
            this.failureBackoff = configuredFailureBackoff;
            this.clock = configuredClock;
        } else {
            this.gatewayRestClient = null;
            this.clientId = "";
            this.clientSecret = "";
            this.tokenPath = "";
            this.clock = configuredClock;
            this.failureBackoff = Duration.ZERO;
        }
        this.platformProvider = provider;
    }

    /**
     * Returns a token for one destination; fails fast while it backs off.
     *
     * @param audience destination service id
     * @param scope destination scope registered in ScopeCatalog
     * @return bearer token
     */
    public String tokenFor(String audience, String scope) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        UUID organizationId = authentication != null
                && authentication.getDetails() instanceof GatewayPrincipal principal
                ? principal.organizationId() : null;
        return tokenFor(audience, scope, organizationId);
    }

    /** Returns a token for one destination in the supplied organization.
     * @param audience destination service id
     * @param scope destination scope registered in ScopeCatalog
     * @param organizationId organization, or null for a global call
     * @return bearer token
     */
    public String tokenFor(String audience, String scope, UUID organizationId) {
        return tokenFor(audience, scope, organizationId, null);
    }

    /**
     * Returns a token for one destination in the supplied organization, attributed to an acting
     * person: Users signs the actor as the {@code on_behalf_of} claim and the Gateway turns it
     * into the {@code X-Delegated-User} header a peer compares with the identity it asked for,
     * because a client-supplied value of that reserved header is stripped.
     *
     * @param audience destination service id
     * @param scope destination scope registered in ScopeCatalog
     * @param organizationId organization, or null for a global call
     * @param onBehalfOf acting person, or null for a plain machine call
     * @return bearer token
     */
    // PMD.CommentSize conflicts with the per-parameter javadoc Checkstyle requires.
    @SuppressWarnings("PMD.CommentSize")
    public String tokenFor(String audience, String scope, UUID organizationId, UUID onBehalfOf) {
        if (platformProvider != null) {
            try {
                return platformProvider.token(audience, List.of(scope), onBehalfOf, organizationId);
            } catch (ServiceTokenUnavailableException exception) {
                throw new ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException(
                        "The service token required by a downstream call is unavailable", exception);
            }
        }
        validateConfiguration(audience, scope);
        TokenKey key = new TokenKey(audience, scope, organizationId, onBehalfOf);
        CachedToken cached = tokens.get(key);
        if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
            return cached.accessToken();
        }
        rejectWhileBackingOff(key);
        Object lock = keyLocks.computeIfAbsent(key, ignored -> new Object());
        synchronized (lock) {
            CachedToken rechecked = tokens.get(key);
            if (rechecked != null && rechecked.expiresAt().isAfter(clock.instant())) {
                return rechecked.accessToken();
            }
            rejectWhileBackingOff(key);

            ServiceTokenResponse response;
            try {
                response = gatewayRestClient.post()
                        .uri(tokenPath)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new ServiceTokenRequest(
                                clientId, clientSecret, CLIENT_CREDENTIALS, scope, audience, organizationId,
                                onBehalfOf))
                        .retrieve()
                        .body(ServiceTokenResponse.class);
            } catch (RestClientException exception) {
                backOff(key, exception);
                throw unavailable(exception);
            }
            if (response == null || !StringUtils.hasText(response.accessToken())) {
                backOff(key, null);
                throw unavailable(null);
            }
            retryNotBefore.remove(key);
            cache(key, response);
            return response.accessToken();
        }
    }

    private void rejectWhileBackingOff(TokenKey key) {
        Instant retryAt = retryNotBefore.get(key);
        if (retryAt != null && clock.instant().isBefore(retryAt)) {
            throw unavailable(null);
        }
    }

    /**
     * Opens a backoff window for one destination. The original failure is logged
     * here, once per window: every caller rejected inside the window gets the same
     * causeless message, so this is the only place a real outage leaves a trace.
     *
     * @param key destination whose last request failed
     * @param cause failure that opened the window, when one was thrown
     */
    private void backOff(TokenKey key, Throwable cause) {
        retryNotBefore.put(key, clock.instant().plus(failureBackoff));
        if (cause == null) {
            LOG.warn("TOKEN_FAILURE_BACKOFF_OPENED audience={} scope={} backoff={} response=blank",
                    key.audience(), key.scope(), failureBackoff);
        } else {
            LOG.warn("TOKEN_FAILURE_BACKOFF_OPENED audience={} scope={} backoff={}",
                    key.audience(), key.scope(), failureBackoff, cause);
        }
    }

    private void validateConfiguration(String audience, String scope) {
        if (!StringUtils.hasText(clientId)
                || !StringUtils.hasText(clientSecret)
                || !StringUtils.hasText(tokenPath)
                || !StringUtils.hasText(audience)
                || !StringUtils.hasText(scope)) {
            throw unavailable(null);
        }
    }

    private void cache(TokenKey key, ServiceTokenResponse response) {
        if (response.expiresIn() == null || response.expiresIn() <= REFRESH_SKEW_SECONDS) {
            tokens.remove(key);
            return;
        }
        Instant expiresAt = clock.instant()
                .plusSeconds(response.expiresIn() - REFRESH_SKEW_SECONDS);
        tokens.put(key, new CachedToken(response.accessToken(), expiresAt));
    }

    private ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException unavailable(Throwable cause) {
        String message = "The service token required by a downstream call is unavailable";
        return cause == null
                ? new ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException(message)
                : new ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException(message, cause);
    }

    /** One token per destination, scope, organization and acting person: a
     * delegated token must never be served to a caller that did not ask for
     * that actor.
     * @param audience destination service id
     * @param scope destination scope
     * @param organizationId organization, or null for a global token
     * @param onBehalfOf acting person, or null for a plain machine call
     */
    // PMD.CommentSize conflicts with the per-parameter javadoc Checkstyle requires.
    @SuppressWarnings("PMD.CommentSize")
    private record TokenKey(String audience, String scope, UUID organizationId, UUID onBehalfOf) {
    }

    private record CachedToken(String accessToken, Instant expiresAt) {
    }
}

package com.utn.socialnotifications.chat.directory;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * HTTP adapter of the Users directory (HU3/5, T04; HU3/4, T06).
 *
 * <p>It authenticates like the LLM client: it requests a {@code client_credentials} bearer token from
 * the API Gateway ({@link ServiceTokenProvider}) for the {@code users-service} audience and the scope
 * of the endpoint, and calls through the gateway with {@code Authorization: Bearer}. A {@code 403} is a
 * wrong scope or audience and is not retried.</p>
 *
 * <p>The organization of a call travels as the {@code organization_id} query parameter (platform
 * contract P9): the gateway strips {@code X-Organization-Id} from service tokens, so a header would
 * never reach Users and every account would resolve as missing.</p>
 *
 * <p>Transient failures (timeouts, {@code 5xx}, {@code 429}) are retried; a {@code 404} becomes a
 * {@link UserNotFoundException} and every other refusal a {@link UserDirectoryException} carrying the
 * status to answer with.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class HttpUserDirectoryClient implements UserDirectoryPort {

    /** Scope required to search the directory. */
    public static final String SCOPE_SEARCH = "users.directory.search";

    /** Scope required to look up one account. */
    public static final String SCOPE_LOOKUP = "users.identity.lookup";

    /** Scope required to look up a batch of accounts. */
    public static final String SCOPE_BY_IDS = "users.directory.by-ids";

    /** Path of the search endpoint. */
    private static final String SEARCH_PATH = "/search";

    /** Path of the lookup endpoint. */
    private static final String LOOKUP_PATH = "/lookup/";

    /** Path of the batch lookup endpoint. */
    private static final String BY_IDS_PATH = "/by-ids";

    /** Query parameter a service uses to assert the organization of its call (P9). */
    static final String ORGANIZATION_PARAM = "organization_id";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpUserDirectoryClient.class);

    /** Base URL of the Users directory, through the gateway. */
    private final String endpoint;

    /** Audience of the token request ({@code users-service}). */
    private final String audience;

    /** Maximum number of attempts. */
    private final int maxRetries;

    /** HTTP client. */
    private final RestTemplate restTemplate;

    /** Provider of M2M {@code client_credentials} bearer tokens. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Creates the client from configuration.
     *
     * @param baseUrl base URL of the Users directory.
     * @param targetAudience audience of the token request.
     * @param timeoutMs connect and read timeout, in milliseconds.
     * @param retries maximum number of attempts.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider provider of M2M bearer tokens.
     */
    @Autowired
    public HttpUserDirectoryClient(
            @Value("${app.chat.directory.endpoint}") final String baseUrl,
            @Value("${app.chat.directory.audience:users-service}") final String targetAudience,
            @Value("${app.chat.directory.timeout-ms:1500}") final long timeoutMs,
            @Value("${app.chat.directory.max-retries:3}") final int retries,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider provider) {
        this(baseUrl, targetAudience,
                restTemplateBuilder
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .readTimeout(Duration.ofMillis(timeoutMs))
                        .build(),
                retries, provider);
    }

    /**
     * Testing constructor with an injected client and token provider.
     *
     * @param baseUrl base URL of the Users directory.
     * @param targetAudience audience of the token request.
     * @param template HTTP client.
     * @param retries maximum number of attempts.
     * @param provider provider of M2M bearer tokens.
     */
    HttpUserDirectoryClient(final String baseUrl, final String targetAudience, final RestTemplate template,
                            final int retries, final ServiceTokenProvider provider) {
        this.endpoint = baseUrl;
        this.audience = targetAudience;
        this.restTemplate = template;
        this.maxRetries = retries;
        this.tokenProvider = provider;
    }

    @Override
    public DirectorySearchPage search(final String q, final int page, final int size, final UUID organizationId) {
        final String url = UriComponentsBuilder.fromUriString(endpoint + SEARCH_PATH)
                .queryParam("q", q)
                .queryParam("page", page)
                .queryParam("size", size)
                .build()
                .toUriString();
        return execute(HttpMethod.GET, url, null, DirectorySearchPage.class, SCOPE_SEARCH, organizationId);
    }

    @Override
    public DirectoryLookup lookup(final UUID userId, final UUID organizationId) {
        return execute(HttpMethod.GET, endpoint + LOOKUP_PATH + userId, null, DirectoryLookup.class, SCOPE_LOOKUP,
                organizationId);
    }

    @Override
    public List<DirectoryBatchEntry> byIds(final List<UUID> userIds, final UUID organizationId) {
        final DirectoryBatchEntry[] result = execute(HttpMethod.POST, endpoint + BY_IDS_PATH,
                new DirectoryByIdsRequest(userIds), DirectoryBatchEntry[].class, SCOPE_BY_IDS, organizationId);
        return List.of(result);
    }

    /**
     * Runs one request with retries, mapping failures to the module's exceptions.
     *
     * @param method HTTP method.
     * @param url target URL.
     * @param body request body, null for a GET.
     * @param type response type.
     * @param scope scope required by the endpoint.
     * @param organizationId organization the call acts in, sent as the {@code organization_id} parameter.
     * @param <T> response type.
     * @return the parsed body.
     */
    private <T> T execute(final HttpMethod method, final String url, final Object body,
                          final Class<T> type, final String scope, final UUID organizationId) {
        final String target = withOrganization(url, organizationId);
        final String token = token(scope, organizationId);
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                throw new UserDirectoryException(HttpStatus.SERVICE_UNAVAILABLE.value(), "INTERRUPTED");
            }
            try {
                return read(send(method, target, body, type, token));
            } catch (ResourceAccessException ex) {
                handleTransient(ex, attempt);
            } catch (HttpStatusCodeException ex) {
                final HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
                handleStatus(status, ex, attempt);
            }
        }
        throw new UserDirectoryException(HttpStatus.SERVICE_UNAVAILABLE.value(), "UNAVAILABLE");
    }

    /**
     * Sends one request with the given bearer token.
     *
     * @param method HTTP method.
     * @param url target URL.
     * @param body request body, null for a GET.
     * @param type response type.
     * @param token bearer token.
     * @param <T> response type.
     * @return the upstream response.
     */
    private <T> ResponseEntity<T> send(final HttpMethod method, final String url, final Object body,
                                       final Class<T> type, final String token) {
        return restTemplate.exchange(url, method, new HttpEntity<>(body, headers(token)), type);
    }

    /**
     * Adds the organization of the call as the P9 query parameter, when there is one.
     *
     * @param url target URL.
     * @param organizationId validated organization context, null for a legacy call.
     * @return the URL to call.
     */
    private static String withOrganization(final String url, final UUID organizationId) {
        if (organizationId == null) {
            return url;
        }
        return UriComponentsBuilder.fromUriString(url)
                .queryParam(ORGANIZATION_PARAM, organizationId)
                .build()
                .toUriString();
    }

    /**
     * Returns the body of a successful response.
     *
     * @param response upstream response.
     * @param <T> response type.
     * @return the parsed body.
     */
    private <T> T read(final ResponseEntity<T> response) {
        if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
            return response.getBody();
        }
        throw new UserDirectoryException(HttpStatus.BAD_GATEWAY.value(), "EMPTY_RESPONSE");
    }

    /**
     * Handles a transient transport failure: retries while attempts remain, otherwise gives up.
     *
     * @param cause transport failure.
     * @param attempt current attempt number.
     */
    private void handleTransient(final RuntimeException cause, final int attempt) {
        if (attempt >= maxRetries) {
            throw new UserDirectoryException(HttpStatus.SERVICE_UNAVAILABLE.value(), "UNAVAILABLE", cause);
        }
    }

    /**
     * Handles a non-401 upstream status: retries the transient ones, maps the rest to the module's
     * exceptions.
     *
     * @param status upstream status, possibly null.
     * @param cause upstream failure.
     * @param attempt current attempt number.
     */
    private void handleStatus(final HttpStatus status, final HttpStatusCodeException cause, final int attempt) {
        if (isRetryable(status) && attempt < maxRetries) {
            return;
        }
        if (status == HttpStatus.NOT_FOUND) {
            throw new UserNotFoundException(cause);
        }
        throw mapped(status, cause);
    }

    /**
     * Maps a non-retryable upstream status to the module's exception, preserving the cause.
     *
     * @param status upstream status, possibly null.
     * @param cause upstream failure.
     * @return the exception to throw.
     */
    private UserDirectoryException mapped(final HttpStatus status, final RuntimeException cause) {
        if (status == HttpStatus.FORBIDDEN) {
            return new UserDirectoryException(HttpStatus.FORBIDDEN.value(), "SCOPE", cause);
        }
        if (status == HttpStatus.BAD_REQUEST) {
            return new UserDirectoryException(HttpStatus.BAD_REQUEST.value(), "BAD_REQUEST", cause);
        }
        if (status == HttpStatus.TOO_MANY_REQUESTS) {
            return new UserDirectoryException(HttpStatus.TOO_MANY_REQUESTS.value(), "RATE_LIMITED", cause);
        }
        LOGGER.warn("Users directory answered an unexpected status: {}", status);
        return new UserDirectoryException(HttpStatus.BAD_GATEWAY.value(), "UPSTREAM_ERROR", cause);
    }

    /**
     * Answers whether a status is worth retrying.
     *
     * @param status upstream status, possibly null.
     * @return true for a server error or a rate limit.
     */
    private boolean isRetryable(final HttpStatus status) {
        return status != null && (status.is5xxServerError() || status == HttpStatus.TOO_MANY_REQUESTS);
    }

    /**
     * Requests a bearer token for the endpoint scope.
     *
     * @param scope scope required by the endpoint.
     * @param organizationId organization the token is issued for, null for an organization-less call.
     * @return the access token.
     */
    private String token(final String scope, final UUID organizationId) {
        try {
            return tokenProvider.token(audience, List.of(scope), null, organizationId);
        } catch (ServiceTokenUnavailableException ex) {
            LOGGER.error("Could not obtain the Users directory service token for scope {}", scope, ex);
            throw new UserDirectoryException(HttpStatus.BAD_GATEWAY.value(), "TOKEN", ex);
        }
    }

    /**
     * Builds the headers of an authenticated service-to-service call.
     *
     * @param token bearer token.
     * @return the headers.
     */
    private HttpHeaders headers(final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return headers;
    }
}

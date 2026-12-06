package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Base REST client shared by the provider adapters. It owns the
 * {@link RestClient} built from the injected builder, the configured base URL
 * and the request timeout of {@link WorkspaceGitProperties}, and it is the only
 * place where an HTTP status is translated into a module exception, so no
 * credential ever reaches a message or a log line.
 */
@SuppressWarnings({"PMD.AbstractClassWithoutAbstractMethod", "PMD.CloseResource", "PMD.CommentSize"})
public abstract class AbstractRestGitClient {

    /**
     * Adapter logger. It reports a failed call with its mapped status, never
     * the credential, the request body or the response body.
     */
    private static final Logger LOG = LoggerFactory.getLogger(AbstractRestGitClient.class);

    /** Longest provider explanation written to the log. */
    private static final int MAX_LOGGED_PROVIDER_MESSAGE = 300;

    /**
     * Prefix of the authorization header value.
     */
    private static final String BEARER_PREFIX = "Bearer ";

    /**
     * Media type accepted by the GitHub REST API.
     */
    private static final String GITHUB_ACCEPT = "application/vnd.github+json";

    /**
     * Header that pins the API version used by the caller.
     */
    private static final String GITHUB_API_VERSION_HEADER = "X-GitHub-Api-Version";

    /**
     * API version pinned on every request.
     */
    private static final String GITHUB_API_VERSION = "2022-11-28";

    /**
     * Status returned when the credential is missing or expired.
     */
    private static final int HTTP_UNAUTHORIZED = 401;

    /**
     * Status returned when the credential lacks the required permission.
     */
    private static final int HTTP_FORBIDDEN = 403;

    /**
     * Status returned when the requested resource does not exist.
     */
    private static final int HTTP_NOT_FOUND = 404;

    /**
     * Status returned when the request conflicts with the current state of
     * the resource: a reference update that is not a fast forward, or a read
     * that raced a repository still being generated from a template.
     */
    private static final int HTTP_CONFLICT = 409;

    /**
     * Status returned when the provider understood the request but refuses to
     * apply it, such as creating a reference that already exists.
     */
    private static final int HTTP_UNPROCESSABLE_ENTITY = 422;

    /**
     * Status returned when the provider rate limit is exceeded.
     */
    private static final int HTTP_TOO_MANY_REQUESTS = 429;

    /**
     * Retry delay used when the provider does not send a valid Retry-After.
     */
    private static final long DEFAULT_RETRY_AFTER_SECONDS = 60L;

    /**
     * Client used to reach the provider API at the configured base URL.
     */
    private final RestClient restClient;

    /**
     * Builder kept so a trusted explicit base URL can get its own client.
     */
    private final RestClient.Builder restClientBuilder;

    /**
     * Request factory shared by every client built from the trusted base URLs.
     */
    private final JdkClientHttpRequestFactory requestFactory;

    /**
     * Base URL configured for the provider when no explicit one is supplied.
     */
    private final String defaultBaseUrl;

    /**
     * Clients by effective base URL; every entry is built from a trusted
     * configuration value, never from a request-supplied URL.
     */
    private final Map<String, RestClient> clientsByBaseUrl = new ConcurrentHashMap<>();

    /**
     * Timing of every provider call; log-only unless a subclass sets it.
     */
    private ProvisioningTimings callTimings = ProvisioningTimings.logOnly();

    /**
     * Creates the client on top of the injected builder.
     * @param clientBuilder the builder provided by the application context
     * @param properties the module properties that carry the request timeout
     * @param baseUrl the base URL of the provider API
     */
    protected AbstractRestGitClient(RestClient.Builder clientBuilder, WorkspaceGitProperties properties, String baseUrl) {
        Duration timeout = Duration.ofMillis(properties.getRequestTimeoutMs());
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .build();
        this.requestFactory = new JdkClientHttpRequestFactory(httpClient);
        this.requestFactory.setReadTimeout(timeout);
        this.restClientBuilder = clientBuilder;
        this.defaultBaseUrl = baseUrl;
        this.restClient = clientBuilder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /**
     * Resolves the base URL of a call: the explicit trusted one when present,
     * otherwise the configured default.
     * @param baseUrl the trusted explicit base URL, or null for the default
     * @return the effective base URL
     */
    protected final String effectiveBaseUrl(URI baseUrl) {
        return baseUrl == null ? defaultBaseUrl : baseUrl.toString();
    }

    /**
     * Returns the client for a trusted base URL, building and caching it on
     * first use. No caller-supplied URL reaches this method.
     * @param baseUrl the trusted base URL, or null for the default
     * @return the client bound to that base URL
     */
    private synchronized RestClient clientFor(URI baseUrl) {
        String key = effectiveBaseUrl(baseUrl);
        return clientsByBaseUrl.computeIfAbsent(key,
                base -> restClientBuilder.baseUrl(base).requestFactory(requestFactory).build());
    }

    /**
     * Sets the timings that report each provider call.
     * @param timings the timings to use
     */
    protected final void useTimings(ProvisioningTimings timings) {
        this.callTimings = timings;
    }

    /**
     * Returns the REST client built with the configured base URL and timeout so
     * a subclass can perform a request with its own status translation without
     * changing the shared one.
     * @return the configured REST client
     */
    protected final RestClient rawRestClient() {
        return restClient;
    }

    /**
     * Returns the REST client bound to a trusted explicit base URL, so a
     * subclass can perform a request with its own status translation.
     * @param baseUrl the trusted base URL, or null for the configured default
     * @return the client bound to that base URL
     */
    protected final RestClient rawRestClient(URI baseUrl) {
        return clientFor(baseUrl);
    }

    /**
     * Performs a GET and maps every error status to a module exception.
     * @param path the path template, relative to the configured base URL
     * @param credential the bearer credential, never logged
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body
     */
    protected <T> T get(String path, String credential, ParameterizedTypeReference<T> responseType,
            Object... uriVariables) {
        return get((URI) null, path, credential, responseType, uriVariables);
    }

    /**
     * Performs a GET against a trusted explicit base URL and maps every error
     * status to a module exception.
     * @param baseUrl the trusted base URL, or null for the configured default
     * @param path the path template, relative to the base URL
     * @param credential the bearer credential, never logged
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body
     */
    protected <T> T get(URI baseUrl, String path, String credential, ParameterizedTypeReference<T> responseType,
            Object... uriVariables) {
        return translated(() -> authorized(clientFor(baseUrl).get().uri(path, uriVariables), credential)
                .retrieve().body(responseType), "GET", path);
    }

    /**
     * Performs a GET treating a 404 as an empty result, which is what the
     * callers that probe an optional resource expect.
     * @param path the path template, relative to the configured base URL
     * @param credential the bearer credential, never logged
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body, or empty when the resource is missing
     */
    protected <T> Optional<T> getOptional(String path, String credential,
            ParameterizedTypeReference<T> responseType, Object... uriVariables) {
        return getOptional((URI) null, path, credential, responseType, uriVariables);
    }

    /**
     * Performs a GET against a trusted explicit base URL treating a 404 as an
     * empty result and mapping every other error status to a module exception.
     * @param baseUrl the trusted base URL, or null for the configured default
     * @param path the path template, relative to the base URL
     * @param credential the bearer credential, never logged
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body, or empty when the resource is missing
     */
    protected <T> Optional<T> getOptional(URI baseUrl, String path, String credential,
            ParameterizedTypeReference<T> responseType, Object... uriVariables) {
        return translatedOptional(() -> authorized(clientFor(baseUrl).get().uri(path, uriVariables), credential)
                .retrieve().body(responseType), "GET", path);
    }

    /**
     * Performs a POST and maps every error status to a module exception.
     * @param path the path template, relative to the configured base URL
     * @param credential the bearer credential, never logged
     * @param body the request body
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body
     */
    protected <T> T post(String path, String credential, Object body,
            ParameterizedTypeReference<T> responseType, Object... uriVariables) {
        return post((URI) null, path, credential, body, responseType, uriVariables);
    }

    /**
     * Performs a POST against a trusted explicit base URL and maps every error
     * status to a module exception.
     * @param baseUrl the trusted base URL, or null for the configured default
     * @param path the path template, relative to the base URL
     * @param credential the bearer credential, never logged
     * @param body the request body
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body
     */
    protected <T> T post(URI baseUrl, String path, String credential, Object body,
            ParameterizedTypeReference<T> responseType, Object... uriVariables) {
        return translated(() -> authorized(clientFor(baseUrl).post().uri(path, uriVariables).body(body), credential)
                .retrieve().body(responseType), "POST", path);
    }

    /**
     * Performs a PATCH treating a 404 as an empty result and mapping every
     * other error status to a module exception.
     * @param path the path template, relative to the configured base URL
     * @param credential the bearer credential, never logged
     * @param body the request body
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body, or empty when the resource is missing
     */
    protected <T> Optional<T> patch(String path, String credential, Object body,
            ParameterizedTypeReference<T> responseType, Object... uriVariables) {
        return patch((URI) null, path, credential, body, responseType, uriVariables);
    }

    /**
     * Performs a PATCH against a trusted explicit base URL treating a 404 as an
     * empty result and mapping every other error status to a module exception.
     * @param baseUrl the trusted base URL, or null for the configured default
     * @param path the path template, relative to the base URL
     * @param credential the bearer credential, never logged
     * @param body the request body
     * @param responseType the expected response type
     * @param uriVariables the variables of the path template
     * @param <T> the response type
     * @return the decoded response body, or empty when the resource is missing
     */
    protected <T> Optional<T> patch(URI baseUrl, String path, String credential, Object body,
            ParameterizedTypeReference<T> responseType, Object... uriVariables) {
        return translatedOptional(() -> authorized(clientFor(baseUrl).patch().uri(path, uriVariables).body(body),
                credential).retrieve().body(responseType), "PATCH", path);
    }

    /**
     * Performs a DELETE and maps every error status to a module exception.
     * @param path the path template, relative to the configured base URL
     * @param credential the bearer credential, never logged
     * @param uriVariables the variables of the path template
     */
    protected void delete(String path, String credential, Object... uriVariables) {
        delete((URI) null, path, credential, uriVariables);
    }

    /**
     * Performs a DELETE against a trusted explicit base URL and maps every
     * error status to a module exception.
     * @param baseUrl the trusted base URL, or null for the configured default
     * @param path the path template, relative to the base URL
     * @param credential the bearer credential, never logged
     * @param uriVariables the variables of the path template
     */
    protected void delete(URI baseUrl, String path, String credential, Object... uriVariables) {
        translated(() -> authorized(clientFor(baseUrl).delete().uri(path, uriVariables), credential)
                .retrieve().toBodilessEntity(), "DELETE", path);
    }

    /**
     * Builds the headers of an authorized request: the bearer credential, the
     * GitHub media type and the pinned API version. It is the helper every
     * adapter uses so no other place has to remember the exact header set.
     * @param credential the installation token or the app JWT, never logged
     * @return the consumer that applies the headers
     */
    protected Consumer<HttpHeaders> credentialHeaders(String credential) {
        return headers -> {
            headers.set(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + credential);
            headers.set(HttpHeaders.ACCEPT, GITHUB_ACCEPT);
            headers.set(GITHUB_API_VERSION_HEADER, GITHUB_API_VERSION);
        };
    }

    /**
     * Applies the credential headers to a request specification.
     * @param spec the request specification
     * @param credential the bearer credential, never logged
     * @return the same specification with the headers applied
     */
    protected RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> spec, String credential) {
        return spec.headers(credentialHeaders(credential));
    }

    private <T> T translated(Supplier<T> call, String method, String operation) {
        long startedAt = System.nanoTime();
        try {
            T result = call.get();
            callTimings.githubCall(method, operation, "ok", System.nanoTime() - startedAt);
            return result;
        } catch (RestClientResponseException ex) {
            callTimings.githubCall(method, operation, String.valueOf(ex.getStatusCode().value()),
                    System.nanoTime() - startedAt);
            throw translate(ex, operation);
        } catch (ResourceAccessException ex) {
            callTimings.githubCall(method, operation, "none", System.nanoTime() - startedAt);
            LOG.warn("The Git provider did not answer the request to {}", operation);
            throw new ProviderTransientException(
                    "The Git provider did not answer the request to " + operation, ex);
        }
    }

    private <T> Optional<T> translatedOptional(Supplier<T> call, String method, String operation) {
        long startedAt = System.nanoTime();
        try {
            T result = call.get();
            callTimings.githubCall(method, operation, "ok", System.nanoTime() - startedAt);
            return Optional.ofNullable(result);
        } catch (RestClientResponseException ex) {
            callTimings.githubCall(method, operation, String.valueOf(ex.getStatusCode().value()),
                    System.nanoTime() - startedAt);
            if (ex.getStatusCode().value() == HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            throw translate(ex, operation);
        } catch (ResourceAccessException ex) {
            callTimings.githubCall(method, operation, "none", System.nanoTime() - startedAt);
            LOG.warn("The Git provider did not answer the request to {}", operation);
            throw new ProviderTransientException(
                    "The Git provider did not answer the request to " + operation, ex);
        }
    }

    /**
     * The explanation the provider gave, flattened and cut short, so a rejection can be diagnosed from the
     * log. Only the response body is read: no header, credential or request content reaches it.
     * @param ex the rejection the provider answered
     * @return the provider message, at most {@value #MAX_LOGGED_PROVIDER_MESSAGE} characters
     */
    private static String providerMessage(RestClientResponseException ex) {
        String body = ex.getResponseBodyAsString().replaceAll("\\s+", " ").strip();
        return body.length() > MAX_LOGGED_PROVIDER_MESSAGE
                ? body.substring(0, MAX_LOGGED_PROVIDER_MESSAGE) + "..." : body;
    }

    private WorkspaceException translate(RestClientResponseException ex, String operation) {
        HttpStatusCode status = ex.getStatusCode();
        LOG.warn("The Git provider rejected the request to {} with status {}: {}", operation, status.value(),
                providerMessage(ex));
        String detail = "The Git provider rejected the request to " + operation
                + " with status " + status.value();
        if (status.value() == HTTP_UNAUTHORIZED) {
            return new ProviderAuthException(detail + ": the credential is missing or expired");
        }
        if (status.value() == HTTP_FORBIDDEN) {
            return new ProviderAuthException(detail + ": the credential lacks the required write permission");
        }
        if (status.value() == HTTP_NOT_FOUND) {
            return new ProviderNotFoundException(detail + ": the resource does not exist");
        }
        if (status.value() == HTTP_CONFLICT) {
            return new RepositoryConflictException(detail + ": the request conflicts with the current state "
                    + "of the repository");
        }
        if (status.value() == HTTP_TOO_MANY_REQUESTS) {
            return new ProviderRateLimitException(detail, retryAfterSeconds(ex));
        }
        if (status.value() == HTTP_UNPROCESSABLE_ENTITY) {
            return new ProviderUnprocessableException(detail);
        }
        if (status.is5xxServerError()) {
            return new ProviderTransientException(detail);
        }
        return new ProviderClientException(detail);
    }

    private static long retryAfterSeconds(RestClientResponseException ex) {
        HttpHeaders headers = ex.getResponseHeaders();
        String header = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (header == null || header.isBlank()) {
            return DEFAULT_RETRY_AFTER_SECONDS;
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException ex2) {
            return DEFAULT_RETRY_AFTER_SECONDS;
        }
    }
}

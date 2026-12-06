package com.utn.socialnotifications.notifications.terms;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Reads active users from tpi-users ({@code GET /api/users/active-ids}, issue #223), optionally scoped to one
 * organization for tenant event fan-out.
 *
 * <p>The call is service-to-service: a {@code client_credentials} token with scope
 * {@value #SCOPE_ACTIVE_IDS}, obtained through {@link ServiceTokenProvider} like the chat directory.
 * The response is a page with {@code content}, {@code page}, {@code size}, {@code total_elements} and
 * {@code total_pages}, ordered by id. {@code content} holds UUID strings; objects with an {@code id} or
 * {@code user_id} field are accepted too.</p>
 *
 * <p>Network errors, 5xx and 429 are retried. Any other failure throws
 * {@link ActiveUserDirectoryException}: the Kafka consumer then retries the event, and the fan-out does
 * not duplicate rows because it skips the users that already got that event.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class HttpActiveUserDirectory implements ActiveUserDirectory {

    /** Scope tpi-users requires on the endpoint. */
    public static final String SCOPE_ACTIVE_IDS = "users.directory.active-ids";

    /** Largest page tpi-users serves. */
    static final int MAX_PAGE_SIZE = 500;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpActiveUserDirectory.class);

    /** Full URL of the endpoint. */
    private final String endpoint;

    /** Token audience (target service id). */
    private final String audience;

    /** Attempts per page. */
    private final int maxRetries;

    /** HTTP client. */
    private final RestTemplate restTemplate;

    /** Service token source. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Creates the adapter with its own HTTP client.
     *
     * @param url full URL of {@code /api/users/active-ids}.
     * @param targetAudience token audience.
     * @param timeoutMs connect and read timeout.
     * @param retries attempts per page.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider service token source.
     */
    public HttpActiveUserDirectory(final String url, final String targetAudience, final long timeoutMs,
                                   final int retries, final RestTemplateBuilder restTemplateBuilder,
                                   final ServiceTokenProvider provider) {
        this(url, targetAudience,
                restTemplateBuilder
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .readTimeout(Duration.ofMillis(timeoutMs))
                        .build(),
                retries, provider);
    }

    HttpActiveUserDirectory(final String url, final String targetAudience, final RestTemplate template,
                            final int retries, final ServiceTokenProvider provider) {
        this.endpoint = url;
        this.audience = targetAudience;
        this.restTemplate = template;
        this.maxRetries = Math.max(1, retries);
        this.tokenProvider = provider;
    }

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public ActiveUserPage fetch(final int page, final int size, final java.util.UUID organizationId) {
        final int pageSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        final UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(endpoint)
                .queryParam("page", page).queryParam("size", pageSize);
        if (organizationId != null) {
            uri.queryParam("organization_id", organizationId);
        }
        final String url = uri.build().toUriString();
        return ActiveUserIdsPageParser.parse(execute(url, organizationId), page);
    }

    private String execute(final String url, final java.util.UUID organizationId) {
        final String token = token(organizationId);
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                throw new ActiveUserDirectoryException("Interrupted while querying active-ids");
            }
            try {
                return read(restTemplate.exchange(url, HttpMethod.GET, entity(token), String.class));
            } catch (ResourceAccessException ex) {
                handleTransient(ex, attempt);
            } catch (HttpStatusCodeException ex) {
                final HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
                handleStatus(status, ex, attempt);
            }
        }
        throw new ActiveUserDirectoryException("tpi-users active-ids is unavailable");
    }

    private String read(final ResponseEntity<String> response) {
        final String body = response.getBody();
        if (!response.getStatusCode().is2xxSuccessful() || body == null || body.isBlank()) {
            throw new ActiveUserDirectoryException("tpi-users active-ids answered without a body");
        }
        return body;
    }

    private void handleTransient(final RuntimeException cause, final int attempt) {
        if (attempt >= maxRetries) {
            throw new ActiveUserDirectoryException("tpi-users active-ids is unreachable", cause);
        }
    }

    private void handleStatus(final HttpStatus status, final HttpStatusCodeException cause, final int attempt) {
        if (status != null && (status.is5xxServerError() || status == HttpStatus.TOO_MANY_REQUESTS)
                && attempt < maxRetries) {
            return;
        }
        LOGGER.warn("tpi-users active-ids answered {}", cause.getStatusCode());
        throw new ActiveUserDirectoryException("tpi-users active-ids answered " + cause.getStatusCode(), cause);
    }

    private String token(final java.util.UUID organizationId) {
        try {
            return tokenProvider.token(audience, List.of(SCOPE_ACTIVE_IDS), null, organizationId);
        } catch (ServiceTokenUnavailableException ex) {
            throw new ActiveUserDirectoryException("Could not obtain a token with scope " + SCOPE_ACTIVE_IDS, ex);
        }
    }

    private HttpEntity<Void> entity(final String token) {
        return new HttpEntity<>(headers(token));
    }

    private HttpHeaders headers(final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token);
        return headers;
    }
}

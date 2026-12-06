package com.utn.socialnotifications.chat.moderation.service;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Implementation of {@link LlmModerationClient} using {@link RestTemplate}.
 *
 * <p>Authenticates via the API Gateway by obtaining a {@code client_credentials}
 * bearer token from {@link ServiceTokenProvider}. The token is cached by the
 * provider until shortly before expiry (convention:
 * {@code skillhub/micro-to-micro-calls-with-a-service-token}).
 *
 * <p>On {@code 403} or after exhausting all attempts the fallback
 * {@code PENDING} verdict is returned so that message flow is not interrupted.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class LlmModerationClientImpl implements LlmModerationClient {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            LlmModerationClientImpl.class);

    /** Query parameter that carries the organization of a service call (platform contract P9). */
    private static final String ORGANIZATION_PARAM = "organization_id";

    /** Maximum allowed retries on transient errors. */
    private final int maxRetries;

    /** Target endpoint URI (full URL through the Gateway). */
    private final String endpointUrl;

    /** Audience sent to the token endpoint ({@code llm-service}). */
    private final String audience;

    /** Scope sent to the token endpoint ({@code llm.moderation.decide}). */
    private final String scope;

    /** Configured RestTemplate for HTTP calls to the LLM service. */
    private final RestTemplate restTemplate;

    /** Provider for M2M {@code client_credentials} bearer tokens. */
    private final ServiceTokenProvider tokenProvider;

    /** Finds the organization the Gateway requires on every call; unset, none is sent. */
    private CohortOrganizationResolver organizations = cohortId -> Optional.empty();

    /**
     * Constructs client with properties from configuration.
     *
     * @param endpoint       endpoint URL (Gateway route to llm-service).
     * @param targetAudience audience for the token request.
     * @param requiredScope  scope for the token request.
     * @param timeoutMs      connection and read timeout in ms.
     * @param retries        maximum retry count.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider       M2M token provider.
     */
    @Autowired
    public LlmModerationClientImpl(
            @Value("${app.chat.moderation.llm.endpoint}")
            final String endpoint,
            @Value("${app.chat.moderation.llm.audience:llm-service}")
            final String targetAudience,
            @Value("${app.chat.moderation.llm.scope:llm.moderation.decide}")
            final String requiredScope,
            @Value("${app.chat.moderation.llm.timeout-ms:2500}")
            final long timeoutMs,
            @Value("${app.chat.moderation.llm.max-retries:3}")
            final int retries,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider provider) {
        this.endpointUrl = endpoint;
        this.audience = targetAudience;
        this.scope = requiredScope;
        this.maxRetries = retries;
        this.restTemplate = restTemplateBuilder
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .readTimeout(Duration.ofMillis(timeoutMs))
                .build();
        this.tokenProvider = provider;
    }

    /**
     * Wires the organization lookup without breaking the existing constructors.
     *
     * @param cohortOrganizations finds the organization that owns a cohort.
     */
    @Autowired
    public void setOrganizations(final CohortOrganizationResolver cohortOrganizations) {
        this.organizations = cohortOrganizations;
    }

    /**
     * Testing constructor allowing custom RestTemplate and token provider injection.
     *
     * @param endpoint       endpoint URL.
     * @param targetAudience audience for the token request.
     * @param requiredScope  scope for the token request.
     * @param template       custom rest template.
     * @param retries        maximum retries.
     * @param provider       M2M token provider.
     */
    public LlmModerationClientImpl(final String endpoint,
                                   final String targetAudience,
                                   final String requiredScope,
                                   final RestTemplate template,
                                   final int retries,
                                   final ServiceTokenProvider provider) {
        this.endpointUrl = endpoint;
        this.audience = targetAudience;
        this.scope = requiredScope;
        this.restTemplate = template;
        this.maxRetries = retries;
        this.tokenProvider = provider;
    }

    @Override
    public LlmModerationResponse evaluate(final LlmModerationRequest request) {
        final long start = System.currentTimeMillis();

        final Optional<UUID> organization = organizations.organizationOf(request.courseCohortId());
        final String token = acquireToken(organization);
        if (token == null) {
            return createFallbackPending(System.currentTimeMillis() - start);
        }

        final LlmModerationResponse response = executeWithRetries(request, token, organization);
        if (response != null) {
            return response;
        }

        LOGGER.warn("No LLM moderation verdict after at most {} attempts. Returning PENDING.", maxRetries);
        return createFallbackPending(System.currentTimeMillis() - start);
    }

    private LlmModerationResponse executeWithRetries(
            final LlmModerationRequest request, final String initialToken, final Optional<UUID> organization) {
        final String url = withOrganization(endpointUrl, organization);
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                return null;
            }
            final HttpEntity<LlmModerationRequest> entity = createEntity(request, initialToken);
            final AttemptOutcome outcome = executeAttempt(url, entity, attempt);

            if (outcome.isSuccess()) {
                return outcome.response();
            }
            if (!outcome.isRetry()) {
                return null;
            }
        }
        return null;
    }

    private AttemptOutcome executeAttempt(
            final String url,
            final HttpEntity<LlmModerationRequest> entity,
            final int attempt) {
        try {
            final ResponseEntity<LlmModerationResponse> response =
                    restTemplate.exchange(
                            url,
                            HttpMethod.POST,
                            entity,
                            LlmModerationResponse.class
                    );

            if (isValidResponse(response)) {
                return AttemptOutcome.success(response.getBody());
            }

            LOGGER.warn("Unexpected LLM moderation response: {}", response.getStatusCode());
            return AttemptOutcome.abort();

        } catch (final ResourceAccessException ex) {
            return handleResourceAccess(ex, attempt);
        } catch (final HttpStatusCodeException ex) {
            return handleHttpStatusCode(ex, attempt);
        } catch (final Exception ex) {
            LOGGER.error("Uncaught exception calling LLM moderation: {}", ex.getMessage(), ex);
            return AttemptOutcome.abort();
        }
    }

    private AttemptOutcome handleResourceAccess(
            final ResourceAccessException ex, final int attempt) {
        LOGGER.warn("Timeout/connection error calling LLM (attempt {}/{}): {}",
                attempt, maxRetries, ex.getMessage());
        if (attempt < maxRetries) {
            return AttemptOutcome.retry();
        }
        return AttemptOutcome.abort();
    }

    private AttemptOutcome handleHttpStatusCode(
            final HttpStatusCodeException ex, final int attempt) {
        final HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        LOGGER.warn("HTTP {} from LLM moderation (attempt {}/{}): {}",
                status, attempt, maxRetries, ex.getResponseBodyAsString());

        if (status == HttpStatus.FORBIDDEN) {
            LOGGER.error("LLM moderation returned 403: the Gateway refused the call (see the body above); "
                    + "check the organization, scope and audience. audience={} scope={}",
                    audience, scope);
            return AttemptOutcome.abort();
        }

        if (isRetryableStatus(status) && attempt < maxRetries) {
            return AttemptOutcome.retry();
        }
        return AttemptOutcome.abort();
    }

    private HttpEntity<LlmModerationRequest> createEntity(
            final LlmModerationRequest request, final String token) {
        return new HttpEntity<>(request, buildHeaders(token));
    }

    /**
     * Adds the organization of the call as the {@code organization_id} query parameter. The Gateway
     * strips {@code X-Organization-Id} from service tokens, so a header never reaches the LLM service.
     *
     * @param url target URL.
     * @param organization owner of the cohort, empty when unknown.
     * @return the URL to call.
     */
    private static String withOrganization(final String url, final Optional<UUID> organization) {
        return organization
                .map(id -> UriComponentsBuilder.fromUriString(url)
                        .queryParam(ORGANIZATION_PARAM, id)
                        .build()
                        .toUriString())
                .orElse(url);
    }

    private boolean isValidResponse(final ResponseEntity<LlmModerationResponse> response) {
        return response.getStatusCode().is2xxSuccessful() && response.getBody() != null;
    }

    private record AttemptOutcome(
            boolean isSuccess,
            boolean isRetry,
            LlmModerationResponse response
    ) {
        static AttemptOutcome success(final LlmModerationResponse res) {
            return new AttemptOutcome(true, false, res);
        }

        static AttemptOutcome retry() {
            return new AttemptOutcome(false, true, null);
        }

        static AttemptOutcome abort() {
            return new AttemptOutcome(false, false, null);
        }
    }

    /**
     * Requests the service token for the organization of the cohort, as every other service client does:
     * the Gateway rejects a token without organization with {@code 403 organization-required}.
     *
     * @param organization owner of the cohort, empty when unknown.
     * @return the bearer token, or null when it cannot be obtained.
     */
    private String acquireToken(final Optional<UUID> organization) {
        try {
            return tokenProvider.token(audience, List.of(scope), null, organization.orElse(null));
        } catch (final ServiceTokenUnavailableException ex) {
            LOGGER.error("Cannot obtain service token for LLM moderation: {}",
                    ex.getMessage(), ex);
            return null;
        }
    }


    private boolean isRetryableStatus(final HttpStatus status) {
        return status != null && (status.is5xxServerError()
                || status == HttpStatus.TOO_MANY_REQUESTS);
    }

    private HttpHeaders buildHeaders(final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        headers.set("X-Request-Id", resolveRequestId());

        final String traceparent = resolveTraceparent();
        if (traceparent != null) {
            headers.set("traceparent", traceparent);
        }
        return headers;
    }

    private String resolveRequestId() {
        final String mdcId = getFirstNonBlankMdc("requestId", "request_id");
        return mdcId != null ? mdcId : UUID.randomUUID().toString();
    }

    private String resolveTraceparent() {
        final String direct = MDC.get("traceparent");
        if (direct != null && !direct.isBlank()) {
            return direct;
        }
        final String traceId = MDC.get("traceId");
        if (traceId == null || traceId.isBlank()) {
            return null;
        }
        final String spanId = MDC.get("span_id");
        final String effectiveSpanId = (spanId != null && !spanId.isBlank())
                ? spanId : "0000000000000001";
        return "00-" + traceId + "-" + effectiveSpanId + "-01";
    }

    private String getFirstNonBlankMdc(final String... keys) {
        for (final String key : keys) {
            final String val = MDC.get(key);
            if (val != null && !val.isBlank()) {
                return val;
            }
        }
        return null;
    }

    private LlmModerationResponse createFallbackPending(final long latencyMs) {
        return new LlmModerationResponse(
                LlmDecision.PENDING,
                null,
                null,
                null,
                null,
                latencyMs
        );
    }
}

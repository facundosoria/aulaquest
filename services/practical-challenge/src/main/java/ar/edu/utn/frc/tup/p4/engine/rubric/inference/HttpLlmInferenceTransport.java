package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

/**
 * HTTP transport for the peer inference API.
 *
 * <p>It sends the exact retained bytes, adds the service identity and the credential from
 * {@link ServiceTokenProvider}, and never interprets a response. The route shape follows the
 * agreed contract; the base URL and credential come from deployment configuration, so the
 * adapter is only registered when an endpoint is configured.
 */
@Component
@ConditionalOnProperty(name = "app.engine.grading.inference.base-url")
@EnableConfigurationProperties(LlmInferenceTransportProperties.class)
@SuppressWarnings("PMD.CommentSize")
public final class HttpLlmInferenceTransport implements LlmInferenceTransport {

    /** Hex characters of the trace span id. */
    private static final int SPAN_ID_LENGTH = 16;

    /** Peer settings supplied by deployment. */
    private final LlmInferenceTransportProperties properties;
    /** Outbound credential. */
    private final org.springframework.beans.factory.ObjectProvider<ServiceTokenProvider> tokens;
    /** Configured client; no retry is attempted here. */
    private final RestClient client;
    /** Persisted owner of the cohort, the only source of the tenant selector. */
    private final PersistedOrganizationLookup organizations;

    /**
     * Builds the transport once an endpoint and a credential source exist.
     * @param properties peer settings
     * @param tokens credential source
     * @param organizationLookup persisted owner of the cohort
     */
    public HttpLlmInferenceTransport(LlmInferenceTransportProperties properties,
            org.springframework.beans.factory.ObjectProvider<ServiceTokenProvider> tokens,
            PersistedOrganizationLookup organizationLookup) {
        this.properties = properties;
        this.tokens = tokens;
        this.organizations = organizationLookup;
        this.client = RestClient.builder()
                .baseUrl(trimTrailingSlash(properties.baseUrl()))
                .requestFactory(requestFactory(properties))
                .build();
    }

    @Override
    public Response post(String courseCohortId, UUID inferenceId, String entityBody) {
        UUID organizationId = organizationOf(courseCohortId);
        return exchange(client.post()
                .uri("/v1/courses/{cohort}/inferences?organization_id={organization}", courseCohortId,
                        organizationId)
                .headers(headers -> {
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    headers.set("Idempotency-Key", inferenceId.toString());
                    correlation(headers, inferenceId);
                    applyCredential(headers, organizationId);
                })
                .body(entityBody.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Override
    public Response get(String courseCohortId, UUID inferenceId) {
        UUID organizationId = organizationOf(courseCohortId);
        return exchange(client.get()
                .uri("/v1/courses/{cohort}/inferences/{inference}?organization_id={organization}", courseCohortId,
                        inferenceId, organizationId)
                .headers(headers -> {
                    correlation(headers, inferenceId);
                    applyCredential(headers, organizationId);
                }));
    }

    @Override
    public Response cancel(String courseCohortId, UUID inferenceId) {
        UUID organizationId = organizationOf(courseCohortId);
        return exchange(client.post()
                .uri("/v1/courses/{cohort}/inferences/{inference}/cancellation?organization_id={organization}",
                        courseCohortId, inferenceId, organizationId)
                .headers(headers -> {
                    correlation(headers, inferenceId);
                    applyCredential(headers, organizationId);
                }));
    }

    /**
     * The Gateway strips the organization header of a service token, so the query parameter is the
     * only channel. It comes from the persisted rows of the cohort, never from the request.
     * @param courseCohortId cohort the call is about
     * @return the persisted owner
     */
    private UUID organizationOf(String courseCohortId) {
        return organizations.ofCohort(courseCohortId).orElseThrow(() ->
                new IllegalStateException("The cohort has no consistent persisted organization"));
    }

    /**
     * Sends the service credential only when one is configured.
     *
     * <p>Gateway authenticates this bearer token and supplies trusted identity headers.
     * The caller must never forge those headers or send an anonymous inference request.
     * @param headers outgoing headers
     * @param organizationId persisted owner of the resource being accessed
     */
    private void applyCredential(org.springframework.http.HttpHeaders headers, UUID organizationId) {
        var provider = tokens == null ? null : tokens.getIfAvailable();
        var value = provider == null ? null : provider.authorizationHeader(organizationId);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Inference requires a service credential through Gateway");
        }
        headers.set("Authorization", value);
    }

    private static org.springframework.http.client.JdkClientHttpRequestFactory requestFactory(
            LlmInferenceTransportProperties properties) {
        var factory = new org.springframework.http.client.JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder().connectTimeout(properties.readTimeout()).build());
        factory.setReadTimeout(properties.readTimeout());
        return factory;
    }

    private static void correlation(org.springframework.http.HttpHeaders headers, UUID inferenceId) {
        headers.set("X-Request-Id", inferenceId.toString());
        headers.set("traceparent", "00-" + inferenceId.toString().replace("-", "") + "-"
                + UUID.randomUUID().toString().replace("-", "").substring(0, SPAN_ID_LENGTH) + "-01");
    }

    private Response exchange(RestClient.RequestHeadersSpec<?> request) {
        return request.exchange((outbound, inbound) -> new Response(inbound.getStatusCode().value(),
                new String(inbound.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8),
                retryAfter(inbound.getHeaders().getFirst("Retry-After"))));
    }

    private static Long retryAfter(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException notSeconds) {
            return null;
        }
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}

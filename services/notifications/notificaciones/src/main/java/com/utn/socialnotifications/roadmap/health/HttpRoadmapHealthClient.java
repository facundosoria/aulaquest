package com.utn.socialnotifications.roadmap.health;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * Gateway-authenticated HTTP adapter for the Roadmap health endpoint.
 */
@Component
public final class HttpRoadmapHealthClient implements RoadmapHealthClient {

    /** Scope required by the Roadmap contract. */
    public static final String SCOPE_HEALTH_READ = "roadmap.health.read";

    /** Roadmap endpoint base URL. */
    private final String endpoint;

    /** Roadmap service audience. */
    private final String audience;

    /** HTTP client. */
    private final RestTemplate restTemplate;

    /** M2M token provider. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Creates the adapter from application configuration.
     *
     * @param baseUrl Roadmap endpoint base URL.
     * @param targetAudience Roadmap service audience.
     * @param timeoutMs HTTP timeout.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider M2M token provider.
     */
    @Autowired
    public HttpRoadmapHealthClient(
            @Value("${app.roadmap.health.endpoint:${app.gateway-url}/api/roadmap}")
            final String baseUrl,
            @Value("${app.roadmap.health.audience:roadmap-service}")
            final String targetAudience,
            @Value("${app.roadmap.health.timeout-ms:1500}")
            final long timeoutMs,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider provider) {
        this(baseUrl, targetAudience,
                restTemplateBuilder
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .readTimeout(Duration.ofMillis(timeoutMs))
                        .build(),
                provider);
    }

    /**
     * Testing constructor.
     *
     * @param baseUrl endpoint base URL.
     * @param targetAudience service audience.
     * @param template HTTP client.
     * @param provider token provider.
     */
    HttpRoadmapHealthClient(final String baseUrl, final String targetAudience,
                            final RestTemplate template, final ServiceTokenProvider provider) {
        this.endpoint = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
        this.audience = Objects.requireNonNull(targetAudience, "targetAudience must not be null");
        this.restTemplate = Objects.requireNonNull(template, "template must not be null");
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
    }

    @Override
    public RoadmapHealthResponse getHealth(final UUID courseId, final UUID organizationId,
                                           final UUID studentId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(studentId, "studentId must not be null");

        final String url = endpointWithoutTrailingSlash()
                + "/courses/" + courseId + "/students/" + studentId + "/health";
        final String token = tokenProvider.token(audience, List.of(SCOPE_HEALTH_READ), null, organizationId);

        try {
            return exchange(url, token);
        } catch (ResourceAccessException exception) {
            throw new RoadmapHealthException("Roadmap health request failed", exception);
        }
    }

    private RoadmapHealthResponse exchange(final String url, final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token);
        final ResponseEntity<RoadmapHealthEnvelope> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), RoadmapHealthEnvelope.class);
        final RoadmapHealthEnvelope body = response.getBody();
        if (body == null || body.data() == null) {
            throw new RoadmapHealthException("Roadmap returned an empty health response");
        }
        if (Boolean.FALSE.equals(body.success())) {
            throw new RoadmapHealthException("Roadmap reported an unsuccessful health response");
        }
        return body.data();
    }

    private String endpointWithoutTrailingSlash() {
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }
}

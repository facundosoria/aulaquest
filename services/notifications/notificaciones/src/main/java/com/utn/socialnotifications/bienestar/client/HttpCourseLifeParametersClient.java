package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.bienestar.port.LivesLimitPort;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * HTTP adapter for the effective PAR-12 of one course, owned by Courses.
 *
 * <p>Courses resolves the cohort override or the global Backoffice default. The adapter only reads
 * {@code value.max_lives}; it never invents a fallback when the parameter is missing.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class HttpCourseLifeParametersClient implements LivesLimitPort {

    /** Parameter key of the lives ceiling. */
    public static final String PARAM_MAX_LIVES = "PAR-12";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpCourseLifeParametersClient.class);

    /** Courses endpoint base URL. */
    private final String endpoint;

    /** Courses service audience. */
    private final String audience;

    /** Scope required to read course parameters. */
    private final String scope;

    /** HTTP client. */
    private final RestTemplate restTemplate;

    /** M2M token provider. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Creates the adapter from application configuration.
     *
     * @param baseUrl Courses endpoint base URL.
     * @param targetAudience Courses service audience.
     * @param targetScope scope required to read course parameters.
     * @param timeoutMs HTTP timeout.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider M2M token provider.
     */
    @Autowired
    public HttpCourseLifeParametersClient(
            @Value("${app.bienestar.lives.course-parameters.endpoint:"
                    + "${app.gateway-url}/api/course}") final String baseUrl,
            @Value("${app.bienestar.lives.course-parameters.audience:course-service}")
            final String targetAudience,
            @Value("${app.bienestar.lives.course-parameters.scope:course.parameters.read}")
            final String targetScope,
            @Value("${app.bienestar.lives.course-parameters.timeout-ms:1500}") final long timeoutMs,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider provider) {
        this(baseUrl, targetAudience, targetScope,
                restTemplateBuilder
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .readTimeout(Duration.ofMillis(timeoutMs))
                        .build(),
                provider);
    }

    /**
     * Testing constructor.
     *
     * @param baseUrl Courses endpoint base URL.
     * @param targetAudience Courses service audience.
     * @param targetScope scope required to read course parameters.
     * @param template HTTP client.
     * @param provider M2M token provider.
     */
    HttpCourseLifeParametersClient(final String baseUrl, final String targetAudience,
                                   final String targetScope, final RestTemplate template,
                                   final ServiceTokenProvider provider) {
        this.endpoint = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
        this.audience = Objects.requireNonNull(targetAudience, "targetAudience must not be null");
        this.scope = Objects.requireNonNull(targetScope, "targetScope must not be null");
        this.restTemplate = Objects.requireNonNull(template, "template must not be null");
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
    }

    @Override
    public Optional<Integer> maxLives(final UUID courseId, final UUID organizationId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final String url = endpointWithoutTrailingSlash() + "/course-cohorts/" + courseId
                + "/parameters/" + PARAM_MAX_LIVES + "?organization_id=" + organizationId;
        final String token;
        try {
            token = tokenProvider.token(audience, List.of(scope), null, organizationId);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Could not acquire a token for the PAR-12 of course {}: {}", courseId,
                    unavailable.getMessage());
            return Optional.empty();
        }
        try {
            return exchange(url, token);
        } catch (HttpStatusCodeException refused) {
            LOGGER.warn("Courses PAR-12 of course {} answered {}", courseId, refused.getStatusCode());
            return Optional.empty();
        } catch (ResourceAccessException unavailable) {
            LOGGER.warn("Courses PAR-12 of course {} is unavailable: {}", courseId,
                    unavailable.getMessage());
            return Optional.empty();
        } catch (RestClientException unavailable) {
            LOGGER.warn("Courses PAR-12 of course {} could not be read: {}", courseId,
                    unavailable.getMessage());
            return Optional.empty();
        }
    }

    private Optional<Integer> exchange(final String url, final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token);
        final ResponseEntity<CourseParameterResponse> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), CourseParameterResponse.class);
        if (response.getBody() == null || response.getBody().value() == null) {
            return Optional.empty();
        }
        final Integer maxLives = response.getBody().value().maxLives();
        if (maxLives == null || maxLives < 0) {
            LOGGER.warn("Courses PAR-12 does not carry a valid max_lives");
            return Optional.empty();
        }
        return Optional.of(maxLives);
    }

    private String endpointWithoutTrailingSlash() {
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }

    /**
     * Wire shape of one effective course parameter.
     *
     * @param key parameter key.
     * @param value PAR-12 value.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CourseParameterResponse(String key, CourseLivesValue value) {
    }

    /**
     * PAR-12 value as Courses returns it.
     *
     * @param initialLives initial lives, not used by this adapter.
     * @param maxLives effective maximum lives.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CourseLivesValue(
            @JsonProperty("initial_lives") Integer initialLives,
            @JsonProperty("max_lives") Integer maxLives) {
    }
}

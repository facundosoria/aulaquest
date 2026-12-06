package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.bienestar.port.CourseNamePort;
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
 * HTTP adapter for the visible course name owned by Courses.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class HttpCourseNameClient implements CourseNamePort {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpCourseNameClient.class);

    /** Courses endpoint base URL. */
    private final String endpoint;

    /** Courses service audience. */
    private final String audience;

    /** Scope required to read course cohorts. */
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
     * @param targetScope scope required to read course cohorts.
     * @param timeoutMs HTTP timeout.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider M2M token provider.
     */
    @Autowired
    public HttpCourseNameClient(
            @Value("${app.course.name.endpoint:${app.gateway-url}/api/course}") final String baseUrl,
            @Value("${app.course.name.audience:course-service}") final String targetAudience,
            @Value("${app.course.name.scope:course.cohorts.read}") final String targetScope,
            @Value("${app.course.name.timeout-ms:1500}") final long timeoutMs,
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
     * @param baseUrl endpoint base URL.
     * @param targetAudience Courses service audience.
     * @param targetScope scope required to read course cohorts.
     * @param template HTTP client.
     * @param provider M2M token provider.
     */
    HttpCourseNameClient(final String baseUrl, final String targetAudience, final String targetScope,
                         final RestTemplate template, final ServiceTokenProvider provider) {
        this.endpoint = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
        this.audience = Objects.requireNonNull(targetAudience, "targetAudience must not be null");
        this.scope = Objects.requireNonNull(targetScope, "targetScope must not be null");
        this.restTemplate = Objects.requireNonNull(template, "template must not be null");
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
    }

    @Override
    public Optional<String> courseName(final UUID courseId, final UUID organizationId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final String url = endpointWithoutTrailingSlash() + "/course-cohorts/" + courseId
                + "?organization_id=" + organizationId;
        final String token;
        try {
            token = tokenProvider.token(audience, List.of(scope), null, organizationId);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Could not acquire a token for the course name of {}: {}", courseId,
                    unavailable.getMessage());
            return Optional.empty();
        }
        try {
            return exchange(url, token);
        } catch (HttpStatusCodeException refused) {
            LOGGER.warn("Course name of {} answered {}", courseId, refused.getStatusCode());
            return Optional.empty();
        } catch (ResourceAccessException unavailable) {
            LOGGER.warn("Course name of {} is unavailable: {}", courseId, unavailable.getMessage());
            return Optional.empty();
        } catch (RestClientException unavailable) {
            LOGGER.warn("Course name of {} could not be read: {}", courseId, unavailable.getMessage());
            return Optional.empty();
        }
    }

    private Optional<String> exchange(final String url, final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token);
        final ResponseEntity<CourseCohortResponse> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), CourseCohortResponse.class);
        if (response.getBody() == null || response.getBody().courseBaseName() == null
                || response.getBody().courseBaseName().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(response.getBody().courseBaseName());
    }

    private String endpointWithoutTrailingSlash() {
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }

    /**
     * Wire shape of the Courses course-cohort response.
     *
     * @param courseBaseName visible course name.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CourseCohortResponse(
            @JsonProperty("course_base_name") String courseBaseName) {
    }
}

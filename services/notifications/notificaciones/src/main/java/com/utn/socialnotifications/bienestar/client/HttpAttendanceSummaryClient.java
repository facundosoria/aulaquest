package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.bienestar.port.AttendanceSummary;
import com.utn.socialnotifications.bienestar.port.AttendanceSummaryPort;
import java.time.Duration;
import java.time.LocalDate;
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
 * HTTP adapter for the weekly attendance summary owned by Courses.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class HttpAttendanceSummaryClient implements AttendanceSummaryPort {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpAttendanceSummaryClient.class);

    /** Courses endpoint base URL. */
    private final String endpoint;

    /** Courses service audience. */
    private final String audience;

    /** Scope required to read attendance. */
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
     * @param targetScope scope required to read attendance.
     * @param timeoutMs HTTP timeout.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider M2M token provider.
     */
    @Autowired
    public HttpAttendanceSummaryClient(
            @Value("${app.course.attendance.endpoint:${app.gateway-url}/api/course}") final String baseUrl,
            @Value("${app.course.attendance.audience:course-service}") final String targetAudience,
            @Value("${app.course.attendance.scope:course.attendance.read}") final String targetScope,
            @Value("${app.course.attendance.timeout-ms:1500}") final long timeoutMs,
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
     * @param targetScope scope required to read attendance.
     * @param template HTTP client.
     * @param provider M2M token provider.
     */
    HttpAttendanceSummaryClient(final String baseUrl, final String targetAudience, final String targetScope,
                                final RestTemplate template, final ServiceTokenProvider provider) {
        this.endpoint = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
        this.audience = Objects.requireNonNull(targetAudience, "targetAudience must not be null");
        this.scope = Objects.requireNonNull(targetScope, "targetScope must not be null");
        this.restTemplate = Objects.requireNonNull(template, "template must not be null");
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
    }

    @Override
    public Optional<AttendanceSummary> summary(final UUID courseId, final UUID organizationId,
                                               final UUID studentId, final LocalDate from, final LocalDate to) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");

        final String url = endpointWithoutTrailingSlash() + "/course-cohorts/" + courseId
                + "/attendance/students/" + studentId + "/summary?organization_id=" + organizationId
                + "&from=" + from + "&to=" + to;
        final String token;
        try {
            token = tokenProvider.token(audience, List.of(scope), null, organizationId);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Could not acquire a token for the attendance of student {} in course {}: {}",
                    studentId, courseId, unavailable.getMessage());
            return Optional.empty();
        }
        try {
            return exchange(url, token);
        } catch (HttpStatusCodeException refused) {
            LOGGER.warn("Attendance of student {} in course {} answered {}", studentId, courseId,
                    refused.getStatusCode());
            return Optional.empty();
        } catch (ResourceAccessException unavailable) {
            LOGGER.warn("Attendance of student {} in course {} is unavailable: {}", studentId, courseId,
                    unavailable.getMessage());
            return Optional.empty();
        } catch (RestClientException unavailable) {
            LOGGER.warn("Attendance of student {} in course {} could not be read: {}", studentId, courseId,
                    unavailable.getMessage());
            return Optional.empty();
        }
    }

    private Optional<AttendanceSummary> exchange(final String url, final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token);
        final ResponseEntity<AttendanceSummaryResponse> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), AttendanceSummaryResponse.class);
        if (response.getBody() == null) {
            return Optional.empty();
        }
        final AttendanceSummaryResponse body = response.getBody();
        return Optional.of(new AttendanceSummary(body.present(), body.total(), body.percentage()));
    }

    private String endpointWithoutTrailingSlash() {
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }

    /**
     * Wire shape of the Courses attendance summary.
     *
     * @param present sum of the status values of the counted classes.
     * @param total classes counted in the range.
     * @param percentage present over total; null when there are no classes.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AttendanceSummaryResponse(
            @JsonProperty("present") double present,
            @JsonProperty("total") int total,
            @JsonProperty("attendance_percent") Double percentage) {
    }
}

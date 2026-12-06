package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseParameterResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseConfigurationResponse;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Reads global and cohort-effective COURSE parameters from Courses through the API Gateway. */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class GatewayCourseParametersClient implements CourseParametersClient {

    /** Provider diagnostics never include tokens or response bodies. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayCourseParametersClient.class);
    /** Query parameter a service caller uses to tell Courses the organization of the cohort. */
    private static final String ORGANIZATION_PARAMETER = "organization_id";

    /** Gateway HTTP client used for parameter reads. */
    private final RestClient gatewayRestClient;
    /** Service-token provider. */
    private final GatewayServiceTokenProvider tokenProvider;
    /** Global parameter catalog route. */
    private final String parametersPath;
    /** Cohort-effective parameter route. */
    private final String cohortParametersPath;
    /** Destination service id used as token audience. */
    private final String destinationServiceId;
    /** Scope required by both parameter routes. */
    private final String destinationScope;

    /**
     * Creates the Courses parameter adapter.
     *
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param globalPath configured global parameter route
     * @param cohortPath configured cohort-effective parameter route
     * @param serviceId Courses service id
     * @param scope configured Courses parameter scope
     */
    public GatewayCourseParametersClient(
            @Qualifier("courseParametersRestClient") RestClient client,
            GatewayServiceTokenProvider provider,
            @Value("${app.courses.parameters-path:/api/course/parameters}") String globalPath,
            @Value("${app.courses.cohort-parameters-path:"
                    + "/api/course/course-cohorts/{courseCohortId}/configuration}") String cohortPath,
            @Value("${app.courses.service-id:course-service}") String serviceId,
            @Value("${app.courses.parameters-scope:course.parameters.read}") String scope) {
        this.gatewayRestClient = client;
        this.tokenProvider = provider;
        this.parametersPath = globalPath;
        this.cohortParametersPath = cohortPath;
        this.destinationServiceId = serviceId;
        this.destinationScope = scope;
    }

    @Override
    public CourseParameters fetch() {
        requirePath(parametersPath);
        String serviceToken = serviceToken(null);
        try {
            CourseParameterResponse[] response = gatewayRestClient.get()
                    .uri(parametersPath)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .retrieve()
                    .body(CourseParameterResponse[].class);
            if (response == null) {
                throw unavailable("Courses returned no global parameter catalog");
            }
            return CourseParameters.fromGlobal(Arrays.asList(response));
        } catch (RestClientException exception) {
            logFailure(exception, null, "global");
            throw new CourseServiceUnavailableException(exception);
        } catch (IllegalArgumentException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }

    @Override
    public CourseParameters fetchForCourse(UUID courseCohortId, UUID organizationId) {
        requireCohortPath();
        if (courseCohortId == null) {
            throw unavailable("Course cohort is required");
        }
        if (organizationId == null) {
            throw unavailable("Course cohort organization is required");
        }
        String serviceToken = serviceToken(organizationId);
        try {
            // Courses compares this parameter with the organization's service-token context.
            CourseConfigurationResponse response = gatewayRestClient.get()
                    .uri(builder -> builder.path(cohortParametersPath)
                            .queryParam(ORGANIZATION_PARAMETER, organizationId)
                            .build(Map.of("courseCohortId", courseCohortId)))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .retrieve()
                    .body(CourseConfigurationResponse.class);
            return CourseParameters.fromConfiguration(response, courseCohortId);
        } catch (RestClientException exception) {
            logFailure(exception, courseCohortId, "configuration");
            throw new CourseServiceUnavailableException(exception);
        } catch (IllegalArgumentException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }

    private String serviceToken(UUID organizationId) {
        if (destinationServiceId == null || destinationServiceId.isBlank()
                || destinationScope == null || destinationScope.isBlank()) {
            throw unavailable("Courses parameter authentication is not configured");
        }
        try {
            String token = organizationId == null ? tokenProvider.tokenFor(destinationServiceId, destinationScope)
                    : tokenProvider.tokenFor(destinationServiceId, destinationScope, organizationId);
            if (token == null || token.isBlank()) {
                throw unavailable("Courses returned a blank service token");
            }
            return token;
        } catch (ServiceTokenUnavailableException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }

    private void requireCohortPath() {
        requirePath(cohortParametersPath);
        if (!cohortParametersPath.contains("{courseCohortId}")) {
            throw unavailable("Courses cohort configuration path must include {courseCohortId}");
        }
    }

    private static void logFailure(RestClientException exception, UUID courseCohortId, String key) {
        String status = exception instanceof RestClientResponseException response
                ? String.valueOf(response.getStatusCode().value()) : "unavailable";
        LOGGER.warn("Courses parameter request failed courseId={} key={} status={}", courseCohortId, key, status);
    }

    private static void requirePath(String path) {
        if (path == null || path.isBlank()) {
            throw unavailable("Courses parameter path is not configured");
        }
    }

    private static CourseServiceUnavailableException unavailable(String message) {
        return new CourseServiceUnavailableException(new IllegalArgumentException(message));
    }

}

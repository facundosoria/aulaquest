package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseStreakSettingsResponse;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Reads course-cohort streak settings through the API Gateway. */
@SuppressWarnings("PMD.CommentSize")
@Service
public final class GatewayCourseStreakSettingsClient implements CourseStreakSettingsClient {

    /** Query parameter a service caller uses to tell Courses the organization of the cohort. */
    private static final String ORGANIZATION_PARAMETER = "organization_id";

    /** Gateway HTTP client. */
    private final RestClient gatewayRestClient;
    /** Service-token provider. */
    private final GatewayServiceTokenProvider tokenProvider;
    /** Configured streak settings route. */
    private final String settingsPath;
    /** Destination service id used as token audience. */
    private final String destinationServiceId;
    /** Scope required by the Courses endpoint. */
    private final String destinationScope;

    /**
     * Creates the streak settings adapter.
     *
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param path configured streak settings route
     * @param serviceId Courses service id
     * @param scope configured Courses scope
     */
    public GatewayCourseStreakSettingsClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            @Value("${app.courses.streak-settings-path:"
                    + "/api/course/course-cohorts/{courseCohortId}/streak-settings}")
            String path,
            @Value("${app.courses.streak-settings-service-id:course-service}")
            String serviceId,
            @Value("${app.courses.streak-settings-scope:course.cohorts.read}")
            String scope) {
        this.gatewayRestClient = client;
        this.tokenProvider = provider;
        this.settingsPath = path;
        this.destinationServiceId = serviceId;
        this.destinationScope = scope;
    }

    @Override
    public StreakSettings fetch(UUID courseCohortId, UUID organizationId) {
        if (settingsPath == null || settingsPath.isBlank() || organizationId == null) {
            throw new CourseServiceUnavailableException();
        }
        try {
            String serviceToken = organizationId == null ? tokenProvider.tokenFor(destinationServiceId, destinationScope)
                    : tokenProvider.tokenFor(destinationServiceId, destinationScope, organizationId);
            // Courses compares this parameter with the organization's service-token context.
            CourseStreakSettingsResponse response = gatewayRestClient.get()
                    .uri(builder -> builder.path(settingsPath)
                            .queryParam(ORGANIZATION_PARAMETER, organizationId)
                            .build(Map.of("courseCohortId", courseCohortId)))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .retrieve()
                    .body(CourseStreakSettingsResponse.class);
            if (response == null) {
                throw new CourseServiceUnavailableException();
            }
            return response.toSettings();
        } catch (ServiceTokenUnavailableException | RestClientException | IllegalArgumentException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }
}

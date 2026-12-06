package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseAccessResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseGitConfigResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseStudentAccessRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseTeachingMembershipResponse;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Validates professor-course assignments through the API Gateway. */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class GatewayCourseAccessClient implements CourseAccessClient {

    /** Authorization scheme used by every Courses request. */
    private static final String BEARER_PREFIX = "Bearer ";
    /** Courses teaching-assignment route through the Gateway. */
    private static final String TEACHING_MEMBERSHIP_PATH =
            "/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}";
    /** Query parameter a service caller uses to tell Courses the organization of the course. */
    private static final String ORGANIZATION_PARAMETER = "organization_id";
    /** Path variable of the cohort in the configuration route. */
    private static final String COHORT_VARIABLE = "courseCohortId";

    /** Gateway HTTP client. */
    private final RestClient gatewayRestClient;
    /** Service-token provider. */
    private final GatewayServiceTokenProvider tokenProvider;
    /** Configured Courses validation route for student enrollment. */
    private final String studentAccessPath;
    /** Destination service id used as token audience. */
    private final String destinationServiceId;
    /** Scope required by the Courses teaching-assignment endpoint. */
    private final String destinationScope;
    /** Student enrollment scope, independent of the teaching-assignment scope. */
    private final String studentScope;
    /** Cohort configuration route, which Courses answers only inside the cohort's organization. */
    private final String cohortPath;
    /** Scope required by the cohort configuration route. */
    private final String cohortScope;
    /** Route for reading a cohort's Git organization. */
    private final String gitConfigPath;
    /** Scope required to read the cohort Git configuration. */
    private final String gitConfigScope;

    /**
     * Creates the Courses adapter.
     *
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param studentPath configured Courses student validation route
     * @param serviceId Courses service id
     * @param scope configured Courses teaching-assignment scope
     * @param enrollmentScope configured Courses student enrollment scope
     * @param environment source of the Courses cohort configuration route and scope
     */
    public GatewayCourseAccessClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            @Value("${app.courses.student-access-path:}") String studentPath,
            @Value("${app.courses.service-id:course-service}") String serviceId,
            @Value("${app.courses.scope:course.teaching-membership.read}") String scope,
            @Value("${app.courses.student-scope:course.enrollment.read}") String enrollmentScope,
            Environment environment) {
        this.gatewayRestClient = client;
        this.tokenProvider = provider;
        this.studentAccessPath = studentPath;
        this.destinationServiceId = serviceId;
        this.destinationScope = scope;
        this.studentScope = enrollmentScope;
        this.cohortPath = environment.getProperty("app.courses.cohort-parameters-path",
                "/api/course/course-cohorts/{courseCohortId}/configuration");
        this.cohortScope = environment.getProperty("app.courses.parameters-scope", "course.parameters.read");
        this.gitConfigPath = environment.getProperty("app.courses.git-config-path",
                "/api/course/course-cohorts/{courseCohortId}/git");
        this.gitConfigScope = environment.getProperty("app.courses.git-config-scope", "course.git-config.read");
    }

    @Override
    public boolean belongsToProfessor(UUID professorId, UUID courseId, UUID organizationId) {
        return activeTeachingRole(professorId, courseId, organizationId)
                .map(role -> "PROFESSOR".equals(role) || "PROFESSOR_READ_ONLY".equals(role) || "GESTOR".equals(role))
                .orElse(false);
    }

    @Override
    public boolean isEditorOf(UUID userId, UUID courseCohortId, UUID organizationId) {
        return activeTeachingRole(userId, courseCohortId, organizationId)
                .map(role -> "PROFESSOR".equals(role) || "GESTOR".equals(role))
                .orElse(false);
    }

    @Override
    public Optional<String> activeTeachingRole(UUID userId, UUID courseCohortId, UUID organizationId) {
        return teachingMembership(userId, courseCohortId, organizationId)
                .filter(CourseTeachingMembershipResponse::active)
                .map(CourseTeachingMembershipResponse::role);
    }

    /**
     * Reads the teaching assignment of one user in one cohort.
     *
     * @param userId user identifier
     * @param courseId course cohort identifier
     * @param organizationId organization the cohort must belong to
     * @return the assignment, or empty when Courses has none
     */
    private Optional<CourseTeachingMembershipResponse> teachingMembership(
            UUID userId, UUID courseId, UUID organizationId) {
        try {
            String serviceToken = organizationId == null
                    ? tokenProvider.tokenFor(destinationServiceId, destinationScope)
                    : tokenProvider.tokenFor(destinationServiceId, destinationScope, organizationId);
            CourseTeachingMembershipResponse response = gatewayRestClient.get()
                    .uri(builder -> builder.path(TEACHING_MEMBERSHIP_PATH)
                            .queryParam(ORGANIZATION_PARAMETER, organizationId)
                            .build(courseId, userId))
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + serviceToken)
                    .retrieve()
                    .body(CourseTeachingMembershipResponse.class);
            if (response == null || response.courseCohortId() == null || response.userId() == null
                    || !response.courseCohortId().equals(courseId) || !response.userId().equals(userId)) {
                throw new CourseServiceUnavailableException();
            }
            return Optional.of(response);
        } catch (HttpClientErrorException.NotFound exception) {
            // Courses uses 404 for missing assignments and nonexistent or inactive cohorts.
            return Optional.empty();
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }

    // Courses scopes a service read by organization_id, so a cohort of another
    // organization answers 404 exactly like a missing one.
    @Override
    public boolean belongsToOrganization(UUID courseId, UUID organizationId) {
        if (cohortPath == null || !cohortPath.contains("{" + COHORT_VARIABLE + "}")) {
            throw new CourseServiceUnavailableException();
        }
        try {
            String serviceToken = organizationId == null ? tokenProvider.tokenFor(destinationServiceId, cohortScope)
                    : tokenProvider.tokenFor(destinationServiceId, cohortScope, organizationId);
            gatewayRestClient.get()
                    .uri(builder -> builder.path(cohortPath)
                            .queryParam(ORGANIZATION_PARAMETER, organizationId)
                            .build(Map.of(COHORT_VARIABLE, courseId)))
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + serviceToken)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound exception) {
            return false;
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }

    @Override
    public boolean hasGitOrganization(UUID courseCohortId, UUID organizationId) {
        if (gitConfigPath == null || !gitConfigPath.contains("{" + COHORT_VARIABLE + "}")) {
            throw new CourseServiceUnavailableException();
        }
        try {
            String serviceToken = tokenProvider.tokenFor(destinationServiceId, gitConfigScope, organizationId);
            CourseGitConfigResponse response = gatewayRestClient.get()
                    .uri(builder -> builder.path(gitConfigPath)
                            .queryParam(ORGANIZATION_PARAMETER, organizationId)
                            .build(Map.of(COHORT_VARIABLE, courseCohortId)))
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + serviceToken)
                    .retrieve()
                    .body(CourseGitConfigResponse.class);
            if (response == null || response.enabled() == null) {
                throw new CourseServiceUnavailableException();
            }
            return response.enabled();
        } catch (HttpClientErrorException.Conflict exception) {
            return false;
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }

    @Override
    public boolean belongsToStudent(UUID studentId, UUID courseId, UUID organizationId) {
        return validate(studentAccessPath, new CourseStudentAccessRequest(studentId, courseId), organizationId);
    }

    private boolean validate(String path, Object request, UUID organizationId) {
        if (path == null || path.isBlank()) {
            throw new CourseServiceUnavailableException();
        }
        try {
            String serviceToken = organizationId == null ? tokenProvider.tokenFor(destinationServiceId, studentScope)
                    : tokenProvider.tokenFor(destinationServiceId, studentScope, organizationId);
            CourseAccessResponse response = gatewayRestClient.post()
                    .uri(builder -> builder.path(path).queryParam(ORGANIZATION_PARAMETER, organizationId).build())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + serviceToken)
                    .body(request)
                    .retrieve()
                    .body(CourseAccessResponse.class);
            if (response == null) {
                throw new CourseServiceUnavailableException();
            }
            return response.assigned();
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw new CourseServiceUnavailableException(exception);
        }
    }
}

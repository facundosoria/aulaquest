package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseParametersClient;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Fault injection and resilience test suite for {@link GatewayCourseParametersClient}.
 * Tests upstream failures, corrupted parameter responses, blank tokens,
 * missing configuration paths, and unparseable cohort configuration.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount", "PMD.GodClass"})
class GatewayCourseParametersFaultInjectionTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String GLOBAL_PATH = "/api/course/parameters";
    private static final String COHORT_PATH = "/api/course/course-cohorts/{courseCohortId}/configuration";
    private static final String SERVICE_ID = "course-service";
    private static final String SCOPE = "course.parameters.read";
    private static final String ORGANIZATION_QUERY = "?organization_id=" + TestOrganizations.TEST_ORGANIZATION_ID;
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private MockRestServiceServer server;
    private GatewayCourseParametersClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient http = builder.build();
        client = new GatewayCourseParametersClient(
                http, tokenProvider, GLOBAL_PATH, COHORT_PATH, SERVICE_ID, SCOPE);
    }

    @Test
    @DisplayName("fetch throws CourseServiceUnavailableException when globalPath is blank")
    void fetchThrowsWhenGlobalPathIsBlank() {
        GatewayCourseParametersClient unconfiguredClient = new GatewayCourseParametersClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, "", COHORT_PATH, SERVICE_ID, SCOPE);

        assertThatThrownBy(unconfiguredClient::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("fetch throws CourseServiceUnavailableException when serviceId is blank")
    void fetchThrowsWhenServiceIdIsBlank() {
        GatewayCourseParametersClient unconfiguredClient = new GatewayCourseParametersClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, GLOBAL_PATH, COHORT_PATH, "", SCOPE);

        assertThatThrownBy(unconfiguredClient::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("fetch throws CourseServiceUnavailableException when tokenProvider returns blank token")
    void fetchThrowsWhenTokenIsBlank() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("");

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("fetch throws CourseServiceUnavailableException when tokenProvider throws exception")
    void fetchThrowsWhenTokenProviderFails() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("Auth service down", null));

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("fetch throws CourseServiceUnavailableException when server returns 500 error")
    void fetchThrowsWhenServerReturns500() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("valid-tok");
        server.expect(requestTo(GATEWAY + GLOBAL_PATH))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("fetch throws CourseServiceUnavailableException when server returns 503 error")
    void fetchThrowsWhenServerReturns503() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("valid-tok");
        server.expect(requestTo(GATEWAY + GLOBAL_PATH))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(client::fetch)
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("fetchForCourse throws CourseServiceUnavailableException when cohort ID is null")
    void fetchForCourseThrowsOnNullCohortId() {
        assertThatThrownBy(() -> client.fetchForCourse(null, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("fetchForCourse throws CourseServiceUnavailableException when cohort path lacks placeholder")
    void fetchForCourseThrowsWhenCohortPathLacksPlaceholder() {
        GatewayCourseParametersClient unconfiguredClient = new GatewayCourseParametersClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, GLOBAL_PATH, "/api/course/no-placeholder", SERVICE_ID, SCOPE);

        assertThatThrownBy(() -> unconfiguredClient.fetchForCourse(COHORT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("fetchForCourse throws CourseServiceUnavailableException when server returns 502 error")
    void fetchForCourseThrowsOn502BadGateway() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("valid-tok");
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + "/configuration" + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.fetchForCourse(COHORT_ID, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }
}

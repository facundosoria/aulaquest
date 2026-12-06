package ar.edu.utn.frc.tup.p4.shared.integration.roadmap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.GatewayRoadmapEligibilityClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Fault injection and wire-level resilience tests for
 * {@link GatewayRoadmapEligibilityClient}.
 * Validates error codes, path resolutions, envelopes, and token integration.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class GatewayRoadmapEligibilityFaultInjectionTest {

    private static final String SERVICE_ID = "roadmap-service";
    private static final String SCOPE = "roadmap.gate.read";
    private static final UUID COURSE_ID =
            UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID STUDENT_ID =
            UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID =
            UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String DEFAULT_PATH =
            "/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility";

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private MockRestServiceServer server;
    private GatewayRoadmapEligibilityClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayRoadmapEligibilityClient(
                builder.build(), tokenProvider, DEFAULT_PATH, SERVICE_ID, SCOPE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"success\":false,", ""})
    void rejectsUnsuccessfulOrMissingSuccessWithPositiveData(String success) {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");
        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COURSE_ID
                + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility"))
                .andRespond(withSuccess("{" + success + "\"data\":{\"eligible\":true}}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
        server.verify();
    }

    @Test
    @DisplayName("check throws RoadmapUnavailableException when path is blank or null")
    void checkThrowsWhenPathIsBlankOrNull() {
        GatewayRoadmapEligibilityClient nullPathClient = new GatewayRoadmapEligibilityClient(
                RestClient.builder().baseUrl("http://gateway.test").build(),
                tokenProvider, null, SERVICE_ID, SCOPE);
        GatewayRoadmapEligibilityClient blankPathClient = new GatewayRoadmapEligibilityClient(
                RestClient.builder().baseUrl("http://gateway.test").build(),
                tokenProvider, "   ", SERVICE_ID, SCOPE);

        assertThatThrownBy(() -> nullPathClient.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
        assertThatThrownBy(() -> blankPathClient.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("check throws RoadmapUnavailableException when token provider fails")
    void checkThrowsWhenTokenProviderFails() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("Gateway down"));

        assertThatThrownBy(() -> client.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("check maps HTTP 403 Forbidden to StudentNotEligibleException")
    void checkMapsForbiddenToStudentNotEligible() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        server.expect(requestTo(expectedUri))
                .andExpect(method(HttpMethod.GET))
                .andExpect(headerDoesNotExist("X-User-Id"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer jwt-token"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"Student is blocked from node\"}"));

        assertThatThrownBy(() -> client.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(StudentNotEligibleException.class);

        server.verify();
    }

    @Test
    @DisplayName("check maps HTTP 404 Not Found to RoadmapResourceNotFoundException")
    void checkMapsNotFoundToResourceNotFound() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        server.expect(requestTo(expectedUri))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"Course not found\"}"));

        assertThatThrownBy(() -> client.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapResourceNotFoundException.class);

        server.verify();
    }

    @Test
    @DisplayName("check maps HTTP 500 and 503 errors to RoadmapUnavailableException")
    void checkMapsServerErrorsToRoadmapUnavailable() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        server.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> client.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);

        server.verify();
    }

    @Test
    @DisplayName("check throws RoadmapUnavailableException when envelope data is null")
    void checkThrowsWhenEnvelopeDataIsNull() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        server.expect(requestTo(expectedUri))
                .andRespond(withSuccess(
                        "{\"success\":true,\"data\":null}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.check(STUDENT_ID, COURSE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);

        server.verify();
    }

    @Test
    @DisplayName("check parses eligible response successfully with custom parameters")
    void checkParsesEligibleResponseSuccessfully() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        String jsonPayload = """
                {
                  "success": true,
                  "message": "Eligible",
                  "data": {
                    "eligible": true,
                    "reason": null,
                    "is_mandatory": true,
                    "attempt_type": "REGULAR",
                    "is_exam": false,
                    "ai_allowed": true
                  }
                }
                """;

        server.expect(requestTo(expectedUri))
                .andExpect(method(HttpMethod.GET))
                .andExpect(headerDoesNotExist("X-User-Id"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer jwt-token"))
                .andRespond(withSuccess(jsonPayload, MediaType.APPLICATION_JSON));

        RoadmapEligibilityResponse response = client.check(STUDENT_ID, COURSE_ID, NODE_ID);

        assertThat(response.eligible()).isTrue();
        assertThat(response.isMandatory()).isTrue();
        assertThat(response.attemptType()).isEqualTo("REGULAR");
        assertThat(response.isExam()).isFalse();
        assertThat(response.aiAllowed()).isTrue();

        server.verify();
    }

    @Test
    @DisplayName("check resolves legacy /autorizaciones/apertura path mapping")
    void checkResolvesLegacyAutorizacionesAperturaPath() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer customServer = MockRestServiceServer.bindTo(builder).build();
        GatewayRoadmapEligibilityClient legacyClient = new GatewayRoadmapEligibilityClient(
                builder.build(),
                tokenProvider,
                "/autorizaciones/apertura",
                SERVICE_ID,
                SCOPE);

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        customServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess(
                        "{\"success\":true,\"data\":{\"eligible\":true}}",
                        MediaType.APPLICATION_JSON));

        RoadmapEligibilityResponse response = legacyClient.check(STUDENT_ID, COURSE_ID, NODE_ID);
        assertThat(response.eligible()).isTrue();

        customServer.verify();
    }

    @Test
    @DisplayName("check resolves basePath without placeholders using fallback suffix")
    void checkResolvesBasePathWithoutPlaceholders() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer customServer = MockRestServiceServer.bindTo(builder).build();
        GatewayRoadmapEligibilityClient fallbackClient = new GatewayRoadmapEligibilityClient(
                builder.build(),
                tokenProvider,
                "/api/roadmap",
                SERVICE_ID,
                SCOPE);

        String expectedUri = "http://gateway.test/api/roadmap/courses/"
                + COURSE_ID + "/students/" + STUDENT_ID + "/nodes/" + NODE_ID + "/eligibility";

        customServer.expect(requestTo(expectedUri))
                .andRespond(withSuccess(
                        "{\"success\":true,\"data\":{\"eligible\":true}}",
                        MediaType.APPLICATION_JSON));

        RoadmapEligibilityResponse response = fallbackClient.check(STUDENT_ID, COURSE_ID, NODE_ID);
        assertThat(response.eligible()).isTrue();

        customServer.verify();
    }

}

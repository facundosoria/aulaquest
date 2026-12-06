package ar.edu.utn.frc.tup.p4.shared.integration.roadmap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.GatewayRoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * Fault injection and resilience test suite for {@link GatewayRoadmapChallengeWindowClient}.
 * Validates path resolution suffixes, query string separators, 404 mapping,
 * envelope failure flags, ID mismatches, and auth token degradation.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount", "PMD.GodClass"})
class GatewayRoadmapChallengeWindowFaultInjectionTest {

    private static final String SERVICE_ID = "roadmap-service";
    private static final String SCOPE = "roadmap.restrictions.read";
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private MockRestServiceServer server;
    private GatewayRoadmapChallengeWindowClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayRoadmapChallengeWindowClient(
                builder.build(), tokenProvider,
                "/api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window",
                SERVICE_ID, SCOPE);
    }

    @Test
    @DisplayName("window throws RoadmapUnavailableException when windowPath is blank")
    void windowThrowsWhenWindowPathIsBlank() {
        GatewayRoadmapChallengeWindowClient unconfiguredClient = new GatewayRoadmapChallengeWindowClient(
                RestClient.builder().baseUrl("http://gateway.test").build(),
                tokenProvider, "", SERVICE_ID, SCOPE);

        assertThatThrownBy(() -> unconfiguredClient.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("window throws RoadmapResourceNotFoundException when server returns 404 NOT_FOUND")
    void windowThrowsNotFoundOn404() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("window-tok");
        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapResourceNotFoundException.class);
    }

    @Test
    @DisplayName("window throws RoadmapUnavailableException when server returns 502 BAD_GATEWAY")
    void windowThrowsUnavailableOn502() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("window-tok");
        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("window throws RoadmapUnavailableException when envelope reports success=false")
    void windowThrowsWhenEnvelopeReportsFailure() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("window-tok");
        String json = """
                {
                  "success": false,
                  "data": null
                }
                """;

        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("window throws RoadmapUnavailableException when data carries mismatched challengeId")
    void windowThrowsOnMismatchedChallengeId() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("window-tok");
        UUID otherChallengeId = UUID.randomUUID();
        String json = """
                {
                  "success": true,
                  "data": {
                    "course_cohort_id": "%s",
                    "challenge_id": "%s",
                    "status": "OPEN"
                  }
                }
                """.formatted(COHORT_ID, otherChallengeId);

        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("window throws RoadmapUnavailableException when tokenProvider throws ServiceTokenUnavailableException")
    void windowThrowsWhenTokenProviderFails() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("Auth down", null));

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("window correctly expands suffix when windowRoute lacks placeholders")
    void windowExpandsSuffixWhenLackingPlaceholders() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer customServer = MockRestServiceServer.bindTo(builder).build();
        GatewayRoadmapChallengeWindowClient suffixClient = new GatewayRoadmapChallengeWindowClient(
                builder.build(), tokenProvider, "/api/roadmap", SERVICE_ID, SCOPE);

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("tok");
        String json = """
                {
                  "success": true,
                  "data": {
                    "course_cohort_id": "%s",
                    "challenge_id": "%s",
                    "status": "OPEN"
                  }
                }
                """.formatted(COHORT_ID, CHALLENGE_ID);

        customServer.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        RoadmapChallengeWindow result = suffixClient.window(COHORT_ID, CHALLENGE_ID, NODE_ID);

        assertThat(result.courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(result.challengeId()).isEqualTo(CHALLENGE_ID);
    }

    @Test
    @DisplayName("window uses & separator when route already contains query parameters")
    void windowUsesAmpersandSeparatorWhenRouteHasQueryParam() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer customServer = MockRestServiceServer.bindTo(builder).build();
        GatewayRoadmapChallengeWindowClient queryClient = new GatewayRoadmapChallengeWindowClient(
                builder.build(), tokenProvider,
                "/api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window?active=true",
                SERVICE_ID, SCOPE);

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("tok");
        String json = """
                {
                  "success": true,
                  "data": {
                    "course_cohort_id": "%s",
                    "challenge_id": "%s",
                    "status": "OPEN"
                  }
                }
                """.formatted(COHORT_ID, CHALLENGE_ID);

        customServer.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?active=true&node_id=" + NODE_ID))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        RoadmapChallengeWindow result = queryClient.window(COHORT_ID, CHALLENGE_ID, NODE_ID);

        assertThat(result.courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(result.challengeId()).isEqualTo(CHALLENGE_ID);
    }
}

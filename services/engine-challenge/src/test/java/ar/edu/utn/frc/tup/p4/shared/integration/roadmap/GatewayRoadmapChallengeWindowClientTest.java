package ar.edu.utn.frc.tup.p4.shared.integration.roadmap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.GatewayRoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Tests the Roadmap challenge-window HTTP contract. */
@ExtendWith(MockitoExtension.class)
class GatewayRoadmapChallengeWindowClientTest {

    private static final String SERVICE_ID = "roadmap-service";
    private static final String SCOPE = "roadmap.restrictions.read";
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private GatewayRoadmapChallengeWindowClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayRoadmapChallengeWindowClient(
                builder.build(), tokenProvider,
                "/api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window",
                SERVICE_ID, SCOPE);
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("window-token");
    }

    @Test
    void requestsTheWindowForTheExactNodeAndDeserializesThePlatformEnvelope() {
        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer window-token"))
                .andRespond(withSuccess(windowEnvelope(CHALLENGE_ID, COHORT_ID), MediaType.APPLICATION_JSON));

        RoadmapChallengeWindow response = client.window(COHORT_ID, CHALLENGE_ID, NODE_ID);

        assertThat(response.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(response.from()).isEqualTo(OffsetDateTime.parse("2026-10-24T00:00:00Z"));
        assertThat(response.until()).isEqualTo(OffsetDateTime.parse("2026-10-31T23:59:59Z"));
        server.verify();
    }

    @Test
    void refusesAWindowWhoseIdentityDoesNotMatchTheRequest() {
        UUID otherChallengeId = UUID.randomUUID();
        expectWindow(otherChallengeId, COHORT_ID);

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapUnavailableException.class);
        server.verify();
    }

    @Test
    void mapsANotFoundWindowToResourceNotFound() {
        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.window(COHORT_ID, CHALLENGE_ID, NODE_ID))
                .isInstanceOf(RoadmapResourceNotFoundException.class);
        server.verify();
    }

    private void expectWindow(UUID challengeId, UUID cohortId) {
        server.expect(requestTo("http://gateway.test/api/roadmap/courses/" + COHORT_ID
                        + "/challenges/" + CHALLENGE_ID + "/window?node_id=" + NODE_ID))
                .andRespond(withSuccess(windowEnvelope(challengeId, cohortId), MediaType.APPLICATION_JSON));
    }

    private static String windowEnvelope(UUID challengeId, UUID cohortId) {
        return """
                {"data":{"challenge_id":"%s","course_cohort_id":"%s",
                 "from":"2026-10-24T00:00:00Z","until":"2026-10-31T23:59:59Z"},
                 "message":null,"success":true,"timestamp":"2026-10-24T00:00:00Z"}
                """.formatted(challengeId, cohortId);
    }
}

package ar.edu.utn.frc.tup.p4.community.integration.roadmap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RoadmapClientTest {

    private static final String GATEWAY_URL = "http://gateway.test";
    private static final String AUDIENCE = "roadmap-service";
    private static final String SCOPE = "roadmap.restrictions.read";
    private static final String SERVICE_TOKEN = "roadmap-token";

    private static final UUID COHORT_ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION_ID = UUID.fromString("7f3c9a10-1111-4222-8333-444455556666");
    private static final UUID CHALLENGE_ID = UUID.fromString("b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2");
    private static final String WINDOW_URL = GATEWAY_URL + "/api/roadmap/courses/" + COHORT_ID
            + "/challenges/" + CHALLENGE_ID + "/window";

    private static final String WINDOW_BODY = """
            {
              "challenge_id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
              "course_cohort_id": "0a1b2c3d-0000-4000-8000-000000000001",
              "from": "2026-10-01T09:00:00-03:00",
              "until": "2026-10-20T23:59:00-03:00",
              "unknown_field": 1
            }
            """;

    private MockRestServiceServer mockServer;
    private ServiceTokenProvider serviceTokenProvider;
    private RoadmapClient client;

    @BeforeEach
    void setUp() {
        final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY_URL);
        mockServer = MockRestServiceServer.bindTo(builder).build();
        serviceTokenProvider = mock(ServiceTokenProvider.class);
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        client = new RoadmapClient(builder.build(), serviceTokenProvider, Duration.ofMinutes(1));
    }

    @Test
    @DisplayName("Parses the window with its offsets, using the roadmap audience and scope")
    void findWindow_whenOk_parsesOffsetDateTimes() {
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + SERVICE_TOKEN))
                .andRespond(withSuccess(WINDOW_BODY, MediaType.APPLICATION_JSON));

        final Optional<ChallengeWindow> window = client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);

        assertThat(window).isPresent();
        assertThat(window.get().challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(window.get().courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(window.get().from().toInstant()).isEqualTo(Instant.parse("2026-10-01T12:00:00Z"));
        assertThat(window.get().until().toInstant()).isEqualTo(Instant.parse("2026-10-21T02:59:00Z"));
        // Roadmap has no organization assertion yet: no actor and no organization in the token.
        verify(serviceTokenProvider).token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID);
        mockServer.verify();
    }

    @Test
    @DisplayName("Keeps a null until as null: the opening never closes for someone")
    void findWindow_whenUntilIsNull_keepsNull() {
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andRespond(withSuccess("""
                        {"challenge_id": "b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2",
                         "course_cohort_id": "0a1b2c3d-0000-4000-8000-000000000001",
                         "from": "2026-10-01T09:00:00Z", "until": null}
                        """, MediaType.APPLICATION_JSON));

        final Optional<ChallengeWindow> window = client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);

        assertThat(window).isPresent();
        assertThat(window.get().until()).isNull();
    }

    @Test
    @DisplayName("Returns empty on 404: the challenge is in no node of the cohort")
    void findWindow_whenNotFound_returnsEmpty() {
        mockServer.expect(once(), requestTo(WINDOW_URL)).andRespond(withResourceNotFound());

        assertThat(client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID)).isEmpty();
    }

    @Test
    @DisplayName("Maps a 5xx to a 503 CommunityException")
    void findWindow_whenServerError_throwsServiceUnavailable() {
        mockServer.expect(once(), requestTo(WINDOW_URL)).andRespond(withServerError());

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a 503 (Courses down behind Roadmap) to a 503 CommunityException")
    void findWindow_whenRoadmapAnswers503_throwsServiceUnavailable() {
        mockServer.expect(once(), requestTo(WINDOW_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a 403 to a 503 CommunityException")
    void findWindow_whenForbidden_throwsServiceUnavailable() {
        mockServer.expect(once(), requestTo(WINDOW_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps an empty body to a 503 CommunityException")
    void findWindow_whenBodyIsNull_throwsServiceUnavailable() {
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a failing service token to a 503 CommunityException")
    void findWindow_whenTokenFails_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID))
                .thenThrow(new IllegalArgumentException("no token"));

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a blank service token to a 503 CommunityException")
    void findWindow_whenTokenBlank_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn("");

        assertUnavailable();
    }

    @Test
    @DisplayName("Reuses a cached window until invalidated")
    void findWindow_whenCalledTwice_hitsCacheUntilInvalidated() {
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andRespond(withSuccess(WINDOW_BODY, MediaType.APPLICATION_JSON));

        final Optional<ChallengeWindow> first = client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);
        final Optional<ChallengeWindow> second = client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);

        assertThat(second).isEqualTo(first);
        mockServer.verify();

        mockServer.reset();
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andRespond(withSuccess(WINDOW_BODY, MediaType.APPLICATION_JSON));
        client.invalidate(COHORT_ID, CHALLENGE_ID);
        client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);
        mockServer.verify();
    }

    @Test
    @DisplayName("Never caches a 404 nor an error")
    void findWindow_afterFailure_queriesAgain() {
        mockServer.expect(once(), requestTo(WINDOW_URL)).andRespond(withResourceNotFound());
        assertThat(client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID)).isEmpty();

        mockServer.reset();
        mockServer.expect(once(), requestTo(WINDOW_URL)).andRespond(withServerError());
        assertUnavailable();

        mockServer.reset();
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andRespond(withSuccess(WINDOW_BODY, MediaType.APPLICATION_JSON));
        assertThat(client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID)).isPresent();
        mockServer.verify();
    }

    @Test
    @DisplayName("Requests the service token with the cohort organization and no on-behalf-of user")
    void findWindow_requestsTheTokenWithTheCohortOrganization() {
        mockServer.expect(once(), requestTo(WINDOW_URL))
                .andRespond(withSuccess(WINDOW_BODY, MediaType.APPLICATION_JSON));

        client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);

        verify(serviceTokenProvider).token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID);
        verifyNoMoreInteractions(serviceTokenProvider);
        mockServer.verify();
    }

    @Test
    @DisplayName("Rejects a missing organization with a generic 404 before any token or HTTP call")
    void findWindow_whenOrganizationIsMissing_failsNotFoundBeforeAnyRemoteCall() {
        assertThatThrownBy(() -> client.findWindow(COHORT_ID, CHALLENGE_ID, null))
                .isInstanceOfSatisfying(CommunityException.class, ce -> {
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).doesNotContain(COHORT_ID.toString());
                });

        verifyNoInteractions(serviceTokenProvider);
        mockServer.verify();
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID))
                .isInstanceOfSatisfying(CommunityException.class, ce -> {
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                });
    }
}

package ar.edu.utn.frc.tup.p4.community.integration.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ChallengeClientOpenCountTest {

    private static final String GATEWAY_URL = "http://gateway.test";
    private static final String AUDIENCE = "engine-challenge-service";
    private static final String SCOPE = "attempts.open.read";
    private static final String SERVICE_TOKEN = "open-count-token";

    private static final UUID ORGANIZATION_ID = UUID.fromString("7f3c9a10-1111-4222-8333-444455556666");
    private static final UUID COHORT_ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE_ID = UUID.fromString("b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2");
    private static final String OPEN_COUNT_URL = GATEWAY_URL + "/api/engine-challenge/courses/" + COHORT_ID
            + "/attempts/open-count?challenge_id=" + CHALLENGE_ID + "&organization_id=" + ORGANIZATION_ID;

    private MockRestServiceServer mockServer;
    private ServiceTokenProvider serviceTokenProvider;
    private ChallengeClient client;

    @BeforeEach
    void setUp() {
        final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY_URL);
        mockServer = MockRestServiceServer.bindTo(builder).build();
        serviceTokenProvider = mock(ServiceTokenProvider.class);
        client = new ChallengeClient(builder.build(), serviceTokenProvider);
    }

    @Test
    @DisplayName("Reads open_count with the attempts.open.read scope, the engine audience and the challenge filter")
    void openAttemptCount_whenOk_returnsCountOfTheChallenge() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + SERVICE_TOKEN))
                .andRespond(withSuccess("{\"open_count\": 3}", MediaType.APPLICATION_JSON));

        assertThat(client.openAttemptCount(ORGANIZATION_ID, COHORT_ID, CHALLENGE_ID)).isEqualTo(3L);
        mockServer.verify();
    }

    @Test
    @DisplayName("Returns zero when the engine reports no open attempts")
    void openAttemptCount_whenZero_returnsZero() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL))
                .andRespond(withSuccess("{\"open_count\": 0, \"extra\": true}", MediaType.APPLICATION_JSON));

        assertThat(client.openAttemptCount(ORGANIZATION_ID, COHORT_ID, CHALLENGE_ID)).isZero();
    }

    @Test
    @DisplayName("Maps a 5xx to a 503 CommunityException")
    void openAttemptCount_whenServerError_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL)).andRespond(withServerError());

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a 403 to a 503 CommunityException, never to an open count")
    void openAttemptCount_whenForbidden_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a 404 to a 503 CommunityException")
    void openAttemptCount_whenNotFound_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL)).andRespond(withResourceNotFound());

        assertUnavailable();
    }

    @Test
    @DisplayName("Rejects a body without a valid open_count with a 502 instead of guessing zero")
    void openAttemptCount_whenBodyHasNoCount_throwsBadGateway() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertBadGateway();
    }

    @Test
    @DisplayName("Rejects a negative open_count with a 502")
    void openAttemptCount_whenNegative_throwsBadGateway() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(once(), requestTo(OPEN_COUNT_URL))
                .andRespond(withSuccess("{\"open_count\": -1}", MediaType.APPLICATION_JSON));

        assertBadGateway();
    }

    @Test
    @DisplayName("Maps a failing service token to a 503 CommunityException")
    void openAttemptCount_whenTokenFails_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenThrow(new IllegalStateException("no token"));

        assertUnavailable();
    }

    @Test
    @DisplayName("Maps a blank service token to a 503 CommunityException")
    void openAttemptCount_whenTokenBlank_throwsServiceUnavailable() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(" ");

        assertUnavailable();
    }

    @Test
    @DisplayName("Does not cache the open count")
    void openAttemptCount_whenCalledTwice_queriesTwice() {
        when(serviceTokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION_ID)).thenReturn(SERVICE_TOKEN);
        mockServer.expect(times(2), requestTo(OPEN_COUNT_URL))
                .andRespond(withSuccess("{\"open_count\": 1}", MediaType.APPLICATION_JSON));

        client.openAttemptCount(ORGANIZATION_ID, COHORT_ID, CHALLENGE_ID);
        client.openAttemptCount(ORGANIZATION_ID, COHORT_ID, CHALLENGE_ID);

        mockServer.verify();
    }

    @Test
    @DisplayName("Rejects a null organization before calling Engine")
    void openAttemptCount_whenOrganizationIsNull_throwsNullPointer() {
        assertThatThrownBy(() -> client.openAttemptCount(null, COHORT_ID, CHALLENGE_ID))
                .isInstanceOf(NullPointerException.class);
        mockServer.verify();
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client.openAttemptCount(ORGANIZATION_ID, COHORT_ID, CHALLENGE_ID))
                .isInstanceOfSatisfying(CommunityException.class, ce -> {
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                    assertThat(ce.getCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(ce.getParams()).containsEntry("dependency", "challenges");
                });
    }

    private void assertBadGateway() {
        assertThatThrownBy(() -> client.openAttemptCount(ORGANIZATION_ID, COHORT_ID, CHALLENGE_ID))
                .isInstanceOfSatisfying(CommunityException.class, ce -> {
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(ce.getType()).isEqualTo(ErrorTypes.BAD_GATEWAY);
                    assertThat(ce.getCode()).isEqualTo(ErrorCode.BAD_GATEWAY);
                    assertThat(ce.getParams()).containsEntry("dependency", "challenges");
                });
    }
}

package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptFinalizationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptFinalizedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

/** Verifies that submission timestamps come from the matching remote attempt. */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalAttemptFinalizationClientTest {

    private static final String PATH = "/api/practical-challenge/attempts/{id}/finalized";
    private static final UUID ATTEMPT_ID = UUID.randomUUID();

    @Mock
    private RestClient restClient;
    @Mock
    private RestClient.RequestHeadersUriSpec<?> uriSpec;
    @Mock
    private RestClient.RequestHeadersSpec<?> headersSpec;
    @Mock
    private RestClient.ResponseSpec responseSpec;
    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    @Test
    void obtainsTheAuthoritativeSubmissionInstant() {
        Instant submittedAt = Instant.parse("2026-09-26T12:15:00Z");
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class))
                .thenReturn(new PracticalAttemptFinalizedResponse(ATTEMPT_ID, true, submittedAt));
        GatewayPracticalAttemptFinalizationClient client = client();

        assertThat(client.submittedAt(ATTEMPT_ID)).isEqualTo(submittedAt);
    }

    @Test
    void refusesToInventAnUnconfirmedSubmissionTime() {
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class))
                .thenReturn(new PracticalAttemptFinalizedResponse(UUID.randomUUID(), true, Instant.now()));

        assertThatThrownBy(() -> client().submittedAt(ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void treatsAnUnknownRemoteAttemptAsNotFinalized() {
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class)).thenThrow(
                org.springframework.web.client.HttpClientErrorException.create(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Not Found",
                        HttpHeaders.EMPTY, new byte[0], null));

        assertThat(client().findSubmission(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void throwsWhenFinalizedPathIsNotConfigured() {
        GatewayPracticalAttemptFinalizationClient unconfigured =
                new GatewayPracticalAttemptFinalizationClient(restClient, tokenProvider,
                        new PracticalChallengeGatewayProperties("", "", "practical-service", "practical.read"), "");

        assertThatThrownBy(() -> unconfigured.findSubmission(ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Tema 05 finalized-attempt route is not configured");
    }

    @Test
    void throwsWhenResponseIsNull() {
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class)).thenReturn(null);

        assertThatThrownBy(() -> client().findSubmission(ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Tema 05 did not confirm this attempt's submission timestamp");
    }

    @Test
    void returnsEmptyWhenAttemptIsNotFinalized() {
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class))
                .thenReturn(new PracticalAttemptFinalizedResponse(ATTEMPT_ID, false, null));

        assertThat(client().findSubmission(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void throwsWhenFinalizedAttemptLacksSubmissionDatetime() {
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class))
                .thenReturn(new PracticalAttemptFinalizedResponse(ATTEMPT_ID, true, null));

        assertThatThrownBy(() -> client().findSubmission(ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A finalized attempt must have a submission timestamp");
    }

    @Test
    void submittedAtThrowsWhenAttemptNotFinalized() {
        when(tokenProvider.tokenFor("practical-service", "practical.read")).thenReturn("token");
        doReturn(uriSpec).when(restClient).get();
        doReturn(headersSpec).when(uriSpec).uri(PATH, ATTEMPT_ID);
        doReturn(headersSpec).when(headersSpec).header(HttpHeaders.AUTHORIZATION, "Bearer token");
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(PracticalAttemptFinalizedResponse.class))
                .thenReturn(new PracticalAttemptFinalizedResponse(ATTEMPT_ID, false, null));

        assertThatThrownBy(() -> client().submittedAt(ATTEMPT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Tema 05 has not finalized this attempt");
    }

    private GatewayPracticalAttemptFinalizationClient client() {
        return new GatewayPracticalAttemptFinalizationClient(restClient, tokenProvider,
                new PracticalChallengeGatewayProperties("", "", "practical-service", "practical.read"), PATH);
    }
}

package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * La consulta a Motor va por el gateway con el token de su audience y scope, y
 * cualquier falla de Motor se traduce en 503 para no archivar a ciegas.
 */
class GatewayChallengeAttemptsClientTest {

    private static final String GATEWAY = "http://gateway";

    private static final String TOKEN_PATH = GATEWAY + "/api/users/public/auth/token";

    private static final UUID COHORT_ID = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");

    private static final String OPEN_COUNT_PATH = GATEWAY + "/api/engine-challenge/courses/"
            + COHORT_ID + "/attempts/open-count?organization_id=" + TestOrganization.ID;

    private MockRestServiceServer server;

    private GatewayChallengeAttemptsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();
        ServiceTokenProvider tokenProvider = ServiceTokenProviderFixtures.http(restClient, TOKEN_PATH);
        client = new GatewayChallengeAttemptsClient(restClient, tokenProvider);
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    private void expectTokenRequest() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andExpect(jsonPath("$.client_id").value("course-service"))
                .andExpect(jsonPath("$.grant_type").value("client_credentials"))
                .andExpect(jsonPath("$.scope").value("attempts.open.read"))
                .andExpect(jsonPath("$.audience").value("engine-challenge-service"))
                .andExpect(jsonPath("$.organization_id").value(TestOrganization.ID.toString()))
                .andRespond(withSuccess(
                        "{\"access_token\":\"" + ServiceTokenProviderFixtures.ACCESS_TOKEN
                                + "\",\"token_type\":\"Bearer\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
    }

    @Test
    void isTheOnlyImplementationWithoutAnyClientProperty() {
        new ApplicationContextRunner()
                .withUserConfiguration(GatewayChallengeAttemptsClient.class)
                .withBean(RestClient.class, () -> RestClient.create(GATEWAY))
                .withBean(ServiceTokenProvider.class, () -> mock(ServiceTokenProvider.class))
                .withPropertyValues("app.client-id=course-service")
                .run(context -> {
                    assertThat(context).hasSingleBean(ChallengeAttemptsClient.class);
                    assertThat(context.getBean(ChallengeAttemptsClient.class)).isInstanceOf(GatewayChallengeAttemptsClient.class);
                });
    }

    @Test
    void returnsTheOpenCountReportedByTheEngine() {
        expectTokenRequest();
        server.expect(once(), requestTo(OPEN_COUNT_PATH))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess("{\"open_count\":3}", MediaType.APPLICATION_JSON));

        assertEquals(3L, client.countOpenAttempts(COHORT_ID, TestOrganization.ID));
    }

    @Test
    void rejectsMissingOrganizationBeforeCallingTheEngine() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> client.countOpenAttempts(COHORT_ID, null));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void reusesTheTokenWhileItIsStillValid() {
        expectTokenRequest();
        server.expect(once(), requestTo(OPEN_COUNT_PATH))
                .andRespond(withSuccess("{\"open_count\":0}", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(OPEN_COUNT_PATH))
                .andRespond(withSuccess("{\"open_count\":1}", MediaType.APPLICATION_JSON));

        assertEquals(0L, client.countOpenAttempts(COHORT_ID, TestOrganization.ID));
        assertEquals(1L, client.countOpenAttempts(COHORT_ID, TestOrganization.ID));
    }

    @Test
    void anEngineErrorIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(OPEN_COUNT_PATH)).andRespond(withServerError());

        assertServiceUnavailable();
    }

    @Test
    void anUnreachableEngineIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(OPEN_COUNT_PATH))
                .andRespond(withException(new IOException("connection refused")));

        assertServiceUnavailable();
    }

    @Test
    void aResponseWithoutOpenCountIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(OPEN_COUNT_PATH))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertServiceUnavailable();
    }

    @Test
    void aFailedTokenRequestIsServiceUnavailable() {
        server.expect(once(), requestTo(TOKEN_PATH)).andRespond(withServerError());

        assertServiceUnavailable();
    }

    @Test
    void aTokenResponseWithoutAccessTokenIsServiceUnavailable() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertServiceUnavailable();
    }

    @Test
    void anEngineThatRejectsTheTokenIsABadGatewayNotAnOutage() {
        expectTokenRequest();
        server.expect(once(), requestTo(OPEN_COUNT_PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertStatus(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void aTokenRequestRejectedForScopeOrAudienceIsServiceUnavailable() {
        server.expect(once(), requestTo(TOKEN_PATH)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private void assertStatus(HttpStatus expected) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> client.countOpenAttempts(COHORT_ID, TestOrganization.ID));
        assertEquals(expected, exception.getStatusCode());
    }

    private void assertServiceUnavailable() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> client.countOpenAttempts(COHORT_ID, TestOrganization.ID));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }
}

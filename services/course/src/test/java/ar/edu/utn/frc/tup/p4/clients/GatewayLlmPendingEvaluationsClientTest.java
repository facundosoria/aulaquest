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
import java.net.SocketTimeoutException;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
 * La consulta al evaluador va por el gateway con el token de su audience y
 * scope, y cualquier falla o respuesta dudosa se traduce en 503 para no
 * archivar ante la duda.
 */
class GatewayLlmPendingEvaluationsClientTest {

    private static final String GATEWAY = "http://gateway";

    private static final String TOKEN_PATH = GATEWAY + "/api/users/public/auth/token";

    private static final UUID COHORT_ID = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    private static final String COUNT_PATH = GATEWAY + "/api/llm/courses/"
            + COHORT_ID + "/pending-evaluations/count?organization_id=" + TestOrganization.ID;
    private static final String OTHER_COUNT_PATH = GATEWAY + "/api/llm/courses/"
            + COHORT_ID + "/pending-evaluations/count?organization_id=" + OTHER_ORGANIZATION;

    private MockRestServiceServer server;

    private GatewayLlmPendingEvaluationsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();
        ServiceTokenProvider tokenProvider = ServiceTokenProviderFixtures.http(restClient, TOKEN_PATH);
        client = new GatewayLlmPendingEvaluationsClient(restClient, tokenProvider, "llm-service");
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    private void expectTokenRequest() {
        expectTokenRequest(TestOrganization.ID, ServiceTokenProviderFixtures.ACCESS_TOKEN);
    }

    private void expectTokenRequest(UUID organizationId, String accessToken) {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andExpect(jsonPath("$.client_id").value("course-service"))
                .andExpect(jsonPath("$.grant_type").value("client_credentials"))
                .andExpect(jsonPath("$.scope").value("llm.evaluation.pending.read"))
                .andExpect(jsonPath("$.audience").value("llm-service"))
                .andExpect(jsonPath("$.organization_id").value(organizationId.toString()))
                .andRespond(withSuccess(
                        "{\"access_token\":\"" + accessToken
                                + "\",\"token_type\":\"Bearer\",\"expires_in\":300}",
                        MediaType.APPLICATION_JSON));
    }

    private void expectCount(String body) {
        server.expect(once(), requestTo(COUNT_PATH))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    void isTheOnlyImplementationWithoutAnyClientProperty() {
        new ApplicationContextRunner()
                .withUserConfiguration(GatewayLlmPendingEvaluationsClient.class)
                .withBean(RestClient.class, () -> RestClient.create(GATEWAY))
                .withBean(ServiceTokenProvider.class, () -> mock(ServiceTokenProvider.class))
                .withPropertyValues("app.client-id=course-service")
                .run(context -> {
                    assertThat(context).hasSingleBean(LlmPendingEvaluationsClient.class);
                    assertThat(context.getBean(LlmPendingEvaluationsClient.class)).isInstanceOf(GatewayLlmPendingEvaluationsClient.class);
                });
    }

    @Test
    void returnsTheCountAndTheOldestPendingReportedByTheEvaluator() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess("{\"course_cohort_id\":\"" + COHORT_ID
                        + "\",\"pending_count\":3,\"oldest_pending_at\":\"2026-10-08T14:30:00Z\"}",
                        MediaType.APPLICATION_JSON));

        PendingEvaluations pending = client.countPending(COHORT_ID, TestOrganization.ID);

        assertEquals(3L, pending.pendingCount());
        assertEquals(OffsetDateTime.parse("2026-10-08T14:30:00Z"), pending.oldestPendingAt());
    }

    @Test
    void rejectsMissingOrganizationBeforeCallingTheEvaluator() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> client.countPending(COHORT_ID, null));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void zeroPendingComesWithoutOldestDate() {
        expectTokenRequest();
        expectCount("{\"pending_count\":0}");

        PendingEvaluations pending = client.countPending(COHORT_ID, TestOrganization.ID);

        assertEquals(0L, pending.pendingCount());
        assertNull(pending.oldestPendingAt());
    }

    @Test
    void reusesTheTokenWhileItIsStillValid() {
        expectTokenRequest();
        expectCount("{\"pending_count\":0}");
        expectCount("{\"pending_count\":1,\"oldest_pending_at\":\"2026-10-08T14:30:00Z\"}");

        assertEquals(0L, client.countPending(COHORT_ID, TestOrganization.ID).pendingCount());
        assertEquals(1L, client.countPending(COHORT_ID, TestOrganization.ID).pendingCount());
    }

    @Test
    void anEvaluatorErrorIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH)).andRespond(withServerError());

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void anUnreachableEvaluatorIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH))
                .andRespond(withException(new IOException("connection refused")));

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aSlowEvaluatorIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH))
                .andRespond(withException(new SocketTimeoutException("read timed out")));

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aResponseWithoutPendingCountIsServiceUnavailable() {
        expectTokenRequest();
        expectCount("{}");

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aNegativePendingCountIsServiceUnavailable() {
        expectTokenRequest();
        expectCount("{\"pending_count\":-1}");

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aPendingCountThatIsNotANumberIsServiceUnavailable() {
        expectTokenRequest();
        expectCount("{\"pending_count\":\"3\"}");

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aDecimalPendingCountIsServiceUnavailableInsteadOfTruncated() {
        expectTokenRequest();
        expectCount("{\"pending_count\":2.5}");

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aLargePendingCountIsAccepted() {
        expectTokenRequest();
        expectCount("{\"pending_count\":3000000000}");

        assertEquals(3_000_000_000L, client.countPending(COHORT_ID, TestOrganization.ID).pendingCount());
    }

    @Test
    void anEmptySuccessfulResponseIsServiceUnavailable() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH)).andRespond(withSuccess());

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void requestsAnOrganizationBoundTokenForEachOrganization() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH))
                .andExpect(header("Authorization", "Bearer " + ServiceTokenProviderFixtures.ACCESS_TOKEN))
                .andRespond(withSuccess("{\"pending_count\":0}", MediaType.APPLICATION_JSON));
        String secondToken = "eyJhbGciOiJub25lIn0.eyJleHAiOjQxMDI0NDQ4MDB9.c2lnMg";
        expectTokenRequest(OTHER_ORGANIZATION, secondToken);
        server.expect(once(), requestTo(OTHER_COUNT_PATH))
                .andExpect(header("Authorization", "Bearer " + secondToken))
                .andRespond(withSuccess("{\"pending_count\":0}", MediaType.APPLICATION_JSON));
        client.countPending(COHORT_ID, TestOrganization.ID);
        client.countPending(COHORT_ID, OTHER_ORGANIZATION);
    }

    @Test
    void anEvaluatorThatForbidsTheCallerIsABadGateway() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertStatus(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void aMalformedOldestDateIsServiceUnavailable() {
        expectTokenRequest();
        expectCount("{\"pending_count\":2,\"oldest_pending_at\":\"ayer\"}");

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aFailedTokenRequestIsServiceUnavailable() {
        server.expect(once(), requestTo(TOKEN_PATH)).andRespond(withServerError());

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aTokenResponseWithoutAccessTokenIsServiceUnavailable() {
        server.expect(once(), requestTo(TOKEN_PATH))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void anEvaluatorThatRejectsTheCallerIsABadGatewayNotAnOutage() {
        expectTokenRequest();
        server.expect(once(), requestTo(COUNT_PATH)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertStatus(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void aTokenRequestRejectedForScopeOrAudienceIsServiceUnavailable() {
        server.expect(once(), requestTo(TOKEN_PATH)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private void assertStatus(HttpStatus expected) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> client.countPending(COHORT_ID, TestOrganization.ID));
        assertEquals(expected, exception.getStatusCode());
    }
}

package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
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
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

/**
 * Authenticated backup-read contract tests against the PR 49 wire shape.
 * Verifies that correction results from Tema 05 can be queried using a service token
 * with the configured authorization scope.
 */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalCorrectionClientTest {

    /**
     * Test attempt identifier used across correction retrieval scenarios.
     */
    private static final UUID ID = UUID.randomUUID();

    /**
     * Mock provider for issuing Gateway service JWT tokens.
     */
    @Mock
    private GatewayServiceTokenProvider tokens;

    /**
     * Target client under test for querying practical corrections.
     */
    private GatewayPracticalCorrectionClient client;

    /**
     * Mock server for simulating Gateway HTTP responses.
     */
    private MockRestServiceServer server;

    /**
     * Configures the test environment and binds the mock REST client.
     */
    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalCorrectionClient(builder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical", "practical-challenge.ping.read"),
                "/attempts/{id}/correction", "/attempts/{attemptId}/corrections/{correctionId}",
                "/attempts/{attemptId}/correction/summary", new ObjectMapper());
        when(tokens.tokenFor("practical", "practical-challenge.ping.read")).thenReturn("service-token");
    }

    /**
     * Verifies that the client sends the Authorization Bearer header with a service JWT
     * and extracts the academic grade correctly while ignoring non-academic fields.
     */
    @Test
    void readsGradeWithServiceJwtAndIgnoresNonAcademicFields() {
        server.expect(requestTo("http://gateway.test/attempts/" + ID + "/correction"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ID
                        + "\",\"status\":\"COMPLETED\",\"quality\":81.25,\"feedback\":[\"ok\"]}",
                        MediaType.APPLICATION_JSON));
        assertThat(client.find(ID).orElseThrow().quality()).isEqualByComparingTo("81.25");
        server.verify();
    }

    @Test
    void gradingPlanNumbersKeepTheirExactPrecision() {
        String weight = "33.333333333333333333";
        server.expect(requestTo("http://gateway.test/attempts/" + ID + "/correction"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ID
                        + "\",\"status\":\"COMPLETED\",\"quality\":82.50,"
                        + "\"required_minimums_met\":false,\"grading_plan\":{\"items\":["
                        + "{\"item_id\":\"tests\",\"weight\":" + weight + ",\"score\":90}]}}",
                        MediaType.APPLICATION_JSON));
        var response = client.find(ID).orElseThrow();
        assertThat(response.gradingPlan().path("items").get(0).path("weight").decimalValue())
                .isEqualByComparingTo(weight);
        assertThat(response.minimumsMet()).isFalse();
        server.verify();
    }

    @Test
    void malformedCorrectionRemainsARetryableClientError() {
        server.expect(requestTo("http://gateway.test/attempts/" + ID + "/correction"))
                .andRespond(withSuccess("{", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.find(ID)).isInstanceOf(RestClientException.class);
    }

    /**
     * Verifies that when Tema 05 returns HTTP 404 Not Found, the client returns an empty
     * Optional rather than inventing a default grade of zero.
     */
    @Test
    void absentCorrectionIsNotAnInventedZeroGrade() {
        server.expect(requestTo("http://gateway.test/attempts/" + ID + "/correction"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(client.find(ID)).isEmpty();
    }

    /**
     * Verifies that the client validates the attempt identifier in the response body
     * and rejects corrections belonging to a different attempt.
     */
    @Test
    void rejectsAnotherAttemptsCorrection() {
        server.expect(requestTo("http://gateway.test/attempts/" + ID + "/correction"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + UUID.randomUUID()
                        + "\",\"status\":\"COMPLETED\",\"quality\":90}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.find(ID)).isInstanceOf(IllegalStateException.class);
    }

    /**
     * Verifies that upstream service unavailability (HTTP 503) propagates as a RestClientException
     * so that the background reconciliation sweep can retry it later.
     */
    @Test
    void unavailableServiceRemainsAnErrorForTheNextSweep() {
        server.expect(requestTo("http://gateway.test/attempts/" + ID + "/correction"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> client.find(ID)).isInstanceOf(org.springframework.web.client.RestClientException.class);
    }
}

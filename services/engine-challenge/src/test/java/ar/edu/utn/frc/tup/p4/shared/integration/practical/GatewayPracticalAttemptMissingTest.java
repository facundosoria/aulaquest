package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptFinalizationClient;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

/**
 * Issue #581: only Tema 05's PRACTICAL_ATTEMPT_NOT_FOUND proves that it lost an attempt. An open
 * attempt answers 200, and a bare 404, another code or an unavailable service is never proof.
 */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalAttemptMissingTest {

    private static final String BASE_URL = "http://gateway.test";
    private static final String PATH = "/api/practical-challenge/attempts/{id}/finalized";
    private static final UUID ATTEMPT_ID = UUID.fromString("58158158-1581-4581-8581-581581581581");
    private static final UUID ORGANIZATION_ID = UUID.fromString("0e9a1c2d-3b4f-4a5b-8c6d-7e8f9a0b1c2d");
    private static final String SERVICE_ID = "practical-service";
    private static final String SCOPE = "practical.read";

    @Mock
    private GatewayServiceTokenProvider tokens;

    private MockRestServiceServer server;
    private GatewayPracticalAttemptFinalizationClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        // The unconfigured-route test never reaches the transport, so this stub stays optional.
        lenient().when(tokens.tokenFor(SERVICE_ID, SCOPE, ORGANIZATION_ID)).thenReturn("org-token");
        client = new GatewayPracticalAttemptFinalizationClient(builder.build(), tokens,
                new PracticalChallengeGatewayProperties("", "", SERVICE_ID, SCOPE), PATH);
    }

    private static String url() {
        return BASE_URL + "/api/practical-challenge/attempts/" + ATTEMPT_ID + "/finalized";
    }

    private void respondNotFound(MediaType type, String body) {
        server.expect(requestTo(url()))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(type).body(body));
    }

    @Test
    void anAttemptTema05ReportsAsNotFoundIsMissing() {
        server.expect(requestTo(url()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer org-token"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"status\":404,\"code\":\"PRACTICAL_ATTEMPT_NOT_FOUND\","
                                + "\"message\":\"Attempt not found\"}"));

        assertThat(client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).isTrue();
        server.verify();
    }

    @Test
    void anOpenAttemptIsNotMissing() {
        server.expect(requestTo(url()))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"finalized\":false}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).isFalse();
    }

    @Test
    void aMissingRouteIsNotAMissingAttempt() {
        respondNotFound(MediaType.APPLICATION_JSON, "{\"status\":404,\"code\":\"ROUTE_NOT_FOUND\"}");

        assertThat(client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).isFalse();
    }

    @Test
    void aBareNotFoundIsNotProof() {
        respondNotFound(MediaType.APPLICATION_JSON, "");

        assertThat(client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).isFalse();
    }

    @Test
    void aGatewayHtmlNotFoundIsNotProof() {
        respondNotFound(MediaType.TEXT_HTML, "<html>Not Found</html>");

        assertThat(client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).isFalse();
    }

    @Test
    void anUnavailableTema05FailsInsteadOfAnsweringMissing() {
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID))
                .isInstanceOf(HttpServerErrorException.class);
    }

    @Test
    void anUnconfiguredRouteFailsInsteadOfAnsweringMissing() {
        GatewayPracticalAttemptFinalizationClient unconfigured = new GatewayPracticalAttemptFinalizationClient(
                RestClient.builder().build(), tokens,
                new PracticalChallengeGatewayProperties("", "", SERVICE_ID, SCOPE), "");

        assertThatThrownBy(() -> unconfigured.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Tema 05 finalized-attempt route is not configured");
    }
}

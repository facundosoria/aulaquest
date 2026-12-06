package ar.edu.utn.frc.tup.p4.shared.integration.theoretical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

/**
 * Issue #512: Tema 04 answers 404 both for "no submission yet" and for "no such attempt"; only
 * the {@code THEORY_ATTEMPT_NOT_FOUND} code (tpi-theoristcal-challenge#189) proves the attempt is gone.
 */
@ExtendWith(MockitoExtension.class)
class GatewayTheoreticalLostAttemptClientTest {
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final String FINALIZED_URL = "http://gateway.test/attempts/" + ATTEMPT + "/finalized";
    private static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    @Mock
    private GatewayServiceTokenProvider tokens;
    private GatewayTheoreticalChallengeClient client;
    private MockRestServiceServer server;

    private static RequestMatcher finalizedRead() {
        return request -> assertThat(request.getURI().toString())
                .isEqualTo(FINALIZED_URL + "?organization_id=" + ORGANIZATION);
    }

    private static String problem(String code) {
        return "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                + "\"detail\":\"no existe el intento\",\"code\":\"" + code + "\","
                + "\"params\":{},\"errors\":[],\"message\":\"no existe el intento\"}";
    }

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayTheoreticalChallengeClient(builder.build(), tokens,
                new TheoreticalChallengeGatewayProperties("/attempts", "/attempts/{id}/provisioning-status",
                        "/attempts/{id}/finalized", "/attempts/{id}/correction",
                        "/challenges/{id}/content-exists", "/contents/{contentId}/copy",
                        "/contents/copies/{challengeId}", "theoretical", "correction.request", "content.copy",
                        "/contents/{id}/descriptor",
                        "/api/theoretical-challenge/challenges/{id}/deactivation-check"));
        lenient().when(tokens.tokenFor("theoretical", "correction.request", ORGANIZATION))
                .thenReturn("service-token");
    }

    @Test
    void theStableNotFoundCodeMeansTheAttemptIsMissing() {
        server.expect(finalizedRead())
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(PROBLEM_JSON)
                        .body(problem(GatewayTheoreticalChallengeClient.ATTEMPT_NOT_FOUND_CODE)));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isTrue();
        server.verify();
    }

    @Test
    void theCodeIsReadFromAPlainJsonBodyToo() {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"THEORY_ATTEMPT_NOT_FOUND\"}"));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isTrue();
    }

    @Test
    void theLegacyNotFoundCodeIsOnlyANotYetSubmittedAttempt() {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(PROBLEM_JSON).body(problem("NOT_FOUND")));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"theory_attempt_not_found", "THEORY_ATTEMPT_NOT_FOUND ", "ATTEMPT_NOT_FOUND", ""})
    void onlyTheExactCodeCountsAsMissing(String code) {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(PROBLEM_JSON).body(problem(code)));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @Test
    void aNotFoundWithoutBodyIsNotProofOfALostAttempt() {
        server.expect(finalizedRead()).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @Test
    void aNotFoundWithAnUnreadableBodyIsNotProofOfALostAttempt() {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("<html>gateway</html>"));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @Test
    void aNotFoundWithoutCodeIsNotProofOfALostAttempt() {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(PROBLEM_JSON)
                        .body("{\"title\":\"Not Found\",\"status\":404}"));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @Test
    void anOpenAttemptThatTema04HoldsIsNotMissing() {
        server.expect(finalizedRead())
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"finalized\":false}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @Test
    void aFinalizedAttemptIsNotMissing() {
        server.expect(finalizedRead())
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT
                        + "\",\"finalized\":true,\"submission_datetime\":\"2026-11-05T12:00:00Z\"}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.isAttemptMissing(ATTEMPT, ORGANIZATION)).isFalse();
    }

    @Test
    void aServerFailureIsNeverReadAsALostAttempt() {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).contentType(PROBLEM_JSON)
                        .body(problem(GatewayTheoreticalChallengeClient.ATTEMPT_NOT_FOUND_CODE)));

        assertThatThrownBy(() -> client.isAttemptMissing(ATTEMPT, ORGANIZATION))
                .isInstanceOf(HttpServerErrorException.class);
    }

    @Test
    void theSubmissionReadStillTreatsTheMissingCodeAsNoSubmission() {
        server.expect(finalizedRead())
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(PROBLEM_JSON)
                        .body(problem(GatewayTheoreticalChallengeClient.ATTEMPT_NOT_FOUND_CODE)));

        assertThat(client.findSubmission(ATTEMPT, ORGANIZATION)).isEmpty();
    }
}

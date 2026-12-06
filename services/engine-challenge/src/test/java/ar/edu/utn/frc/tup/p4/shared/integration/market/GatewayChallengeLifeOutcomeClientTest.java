package ar.edu.utn.frc.tup.p4.shared.integration.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayChallengeLifeOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLifeOutcomeResponse;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Fake-transport tests for Accounting's read-only life-outcome contract. */
@SuppressWarnings("PMD.CommentSize")
class GatewayChallengeLifeOutcomeClientTest {
    private static final String PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/challenges/{attemptId}/life-outcome";
    private static final String SCOPE = "accounting.account.read";

    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID attempt = UUID.randomUUID();
    private final UUID correlation = UUID.randomUUID();
    private MockRestServiceServer server;
    private GatewayServiceTokenProvider tokens;
    private GatewayChallengeLifeOutcomeClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway");
        server = MockRestServiceServer.bindTo(builder).build();
        tokens = Mockito.mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor("accounting-service", SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("token");
        client = new GatewayChallengeLifeOutcomeClient(builder.build(), tokens, PATH, "accounting-service", SCOPE);
    }

    private String url() {
        return "http://gateway/api/accounting/courses/" + course + "/accounts/" + student
                + "/challenges/" + attempt + "/life-outcome";
    }

    private Optional<AccountingLifeOutcomeResponse> fetch() {
        return client.fetchLifeOutcome(TestOrganizations.TEST_ORGANIZATION, course, student, attempt);
    }

    @Test
    void readsTheContractSnapshotWithASignedGetAndNoConfirmationTime() {
        server.expect(requestTo(url()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withSuccess("{\"student_id\":\"" + student + "\",\"course_id\":\"" + course
                        + "\",\"attempt_id\":\"" + attempt + "\",\"settlement_status\":\"ADJUSTED\","
                        + "\"closure_type\":\"COMPLETED\",\"reversed\":false,\"outcome_version\":2,"
                        + "\"result_revision\":2,\"correlation_id\":\"" + correlation + "\","
                        + "\"initial_correlation_id\":\"" + correlation + "\",\"initial_life_delta\":-1,"
                        + "\"initial_life_reason\":\"LIFE_CONSUMED\",\"last_life_delta\":1,"
                        + "\"net_life_delta\":null,\"life_reason\":\"UNKNOWN\",\"confirmed_at\":\"ignored\"}",
                        MediaType.APPLICATION_JSON));

        AccountingLifeOutcomeResponse snapshot = fetch().orElseThrow();

        assertThat(snapshot.settlementStatus()).isEqualTo("ADJUSTED");
        assertThat(snapshot.outcomeVersion()).isEqualTo(2);
        assertThat(snapshot.resultRevision()).isEqualTo(2);
        assertThat(snapshot.correlationId()).isEqualTo(correlation);
        assertThat(snapshot.initialLifeDelta()).isEqualTo(-1);
        assertThat(snapshot.netLifeDelta()).as("null net is unknown, never zero").isNull();
        server.verify();
    }

    @Test
    void notFoundReadsAsNoSnapshot() {
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(fetch()).isEmpty();
        server.verify();
    }

    @Test
    void serverErrorReadsAsNoSnapshot() {
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThat(fetch()).isEmpty();
        server.verify();
    }

    @Test
    void tokenFailureReadsAsNoSnapshotWithoutCallingAccounting() {
        when(tokens.tokenFor("accounting-service", SCOPE, TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("no token", null));

        assertThat(fetch()).isEmpty();
        server.verify();
    }
}

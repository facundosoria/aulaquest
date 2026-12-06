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
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayEconomicOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingEconomicOutcomeResponse;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Fake-transport tests for Accounting's read-only economic-outcome contract. */
class GatewayEconomicOutcomeClientTest {
    private static final String PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/challenges/{attemptId}/economic-outcome";
    private static final String SCOPE = "accounting.account.read";

    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID attempt = UUID.randomUUID();
    private final UUID correlation = UUID.randomUUID();
    private final UUID itemInstance = UUID.randomUUID();
    private MockRestServiceServer server;
    private GatewayServiceTokenProvider tokens;
    private GatewayEconomicOutcomeClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway");
        server = MockRestServiceServer.bindTo(builder).build();
        tokens = Mockito.mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor("accounting-service", SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("org-token");
        when(tokens.tokenFor("accounting-service", SCOPE)).thenReturn("plain-token");
        client = new GatewayEconomicOutcomeClient(builder.build(), tokens, PATH, "accounting-service", SCOPE);
    }

    private String url() {
        return "http://gateway/api/accounting/courses/" + course + "/accounts/" + student
                + "/challenges/" + attempt + "/economic-outcome";
    }

    private Optional<AccountingEconomicOutcomeResponse> fetch() {
        return client.fetchEconomicOutcome(TestOrganizations.TEST_ORGANIZATION, course, student, attempt);
    }

    @Test
    void mapsFull2xxSnapshotInSnakeCaseWithOrgScopedToken() {
        String payload = """
                {
                  "student_id": "%s",
                  "course_id": "%s",
                  "attempt_id": "%s",
                  "settlement_status": "SETTLED",
                  "closure_type": "COMPLETED",
                  "reversed": false,
                  "outcome_version": 1,
                  "result_revision": 0,
                  "correlation_id": "%s",
                  "initial_correlation_id": "%s",
                  "attempt_effect": {
                    "lives": {
                      "status": "CONFIRMED",
                      "net_life_delta": -1,
                      "life_reason": "LIFE_DEDUCTED",
                      "initial_life_delta": -1,
                      "initial_life_reason": "LIFE_DEDUCTED",
                      "last_life_delta": -1
                    },
                    "coins": {
                      "status": "CONFIRMED",
                      "net_amount": 12.50
                    },
                    "items": {
                      "status": "CONFIRMED",
                      "entries": [
                        {
                          "sequence": 1,
                          "occurred_at": "2026-11-12T19:00:00Z",
                          "item_instance_id": "%s",
                          "item_name": "Escudo",
                          "item_type": "SHIELD",
                          "item_effect": "ABSORB_FAILURE",
                          "icon_shape": 1,
                          "icon_variant": "gold",
                          "transition_type": "RESOLVED",
                          "charge_spent": true,
                          "remaining_uses_after": 1,
                          "max_charges": 2,
                          "result_revision": 0
                        }
                      ]
                    }
                  },
                  "account_now": {
                    "observed_at": "2026-11-12T20:00:00Z",
                    "current_lives": 2,
                    "reserved_lives": 0,
                    "max_lives": null,
                    "total_balance": 120.00
                  }
                }
                """.formatted(student, course, attempt, correlation, correlation, itemInstance);

        server.expect(requestTo(url()))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer org-token"))
                .andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));

        AccountingEconomicOutcomeResponse snapshot = fetch().orElseThrow();

        assertThat(snapshot.studentId()).isEqualTo(student);
        assertThat(snapshot.courseId()).isEqualTo(course);
        assertThat(snapshot.attemptId()).isEqualTo(attempt);
        assertThat(snapshot.settlementStatus()).isEqualTo("SETTLED");
        assertThat(snapshot.closureType()).isEqualTo("COMPLETED");
        assertThat(snapshot.reversed()).isFalse();
        assertThat(snapshot.outcomeVersion()).isEqualTo(1);
        assertThat(snapshot.resultRevision()).isZero();
        assertThat(snapshot.attemptEffect().lives().status()).isEqualTo("CONFIRMED");
        assertThat(snapshot.attemptEffect().lives().netLifeDelta()).isEqualTo(-1);
        assertThat(snapshot.attemptEffect().lives().lifeReason()).isEqualTo("LIFE_DEDUCTED");
        assertThat(snapshot.attemptEffect().coins().netAmount()).isEqualByComparingTo(new BigDecimal("12.50"));
        assertThat(snapshot.attemptEffect().items().entries()).hasSize(1);
        assertThat(snapshot.attemptEffect().items().entries().getFirst().itemInstanceId()).isEqualTo(itemInstance);
        assertThat(snapshot.attemptEffect().items().entries().getFirst().chargeSpent()).isTrue();
        assertThat(snapshot.accountNow().observedAt()).isEqualTo(Instant.parse("2026-11-12T20:00:00Z"));
        assertThat(snapshot.accountNow().maxLives()).isNull();
        assertThat(snapshot.accountNow().totalBalance()).isEqualByComparingTo(new BigDecimal("120.00"));
        server.verify();
    }

    @Test
    void usesUnscopedTokenWhenOrganizationIsNull() {
        server.expect(requestTo(url()))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer plain-token"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + attempt + "\"}", MediaType.APPLICATION_JSON));

        assertThat(client.fetchEconomicOutcome(null, course, student, attempt)).isPresent();
        server.verify();
    }

    static Stream<HttpStatus> errorStatuses() {
        return Stream.of(
                HttpStatus.MOVED_PERMANENTLY,
                HttpStatus.FOUND,
                HttpStatus.BAD_REQUEST,
                HttpStatus.UNAUTHORIZED,
                HttpStatus.FORBIDDEN,
                HttpStatus.NOT_FOUND,
                HttpStatus.INTERNAL_SERVER_ERROR,
                HttpStatus.BAD_GATEWAY,
                HttpStatus.SERVICE_UNAVAILABLE);
    }

    @ParameterizedTest
    @MethodSource("errorStatuses")
    void everyNon2xxStatusMapsToEmptyUnavailableAndLogsStatus(HttpStatus status) {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            var responseCreator = withStatus(status);
            if (status == HttpStatus.SERVICE_UNAVAILABLE) {
                HttpHeaders headers = new HttpHeaders();
                headers.set(HttpHeaders.RETRY_AFTER, "30");
                responseCreator.headers(headers);
            }
            server.expect(requestTo(url())).andRespond(responseCreator);

            assertThat(fetch()).isEmpty();
            server.verify();
            assertThat(appender.list)
                    .anySatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains("attemptId=" + attempt)
                            .contains("status=" + status.value()));
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void timeoutMapsToEmptyUnavailable() {
        server.expect(requestTo(url())).andRespond(request -> {
            throw new SocketTimeoutException("read timed out");
        });

        assertThat(fetch()).isEmpty();
        server.verify();
    }

    @Test
    void tokenFailureMapsToEmptyAndLogsSafeCategoryWithoutExceptionMessage() {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            when(tokens.tokenFor("accounting-service", SCOPE, TestOrganizations.TEST_ORGANIZATION))
                    .thenThrow(new ServiceTokenUnavailableException("secret-jwt-token-leak", null));

            assertThat(fetch()).isEmpty();
            server.verify();
            assertThat(appender.list)
                    .anySatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains("attemptId=" + attempt)
                            .contains("reason=token_unavailable")
                            .doesNotContain("secret-jwt-token-leak"));
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void genericRuntimeExceptionsFromPathTokenProviderOrTransportMapToEmptyWithoutLeakingDetails() {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            RestClient plainClient = RestClient.builder().baseUrl("http://gateway").build();
            GatewayEconomicOutcomeClient malformedPathClient = new GatewayEconomicOutcomeClient(
                    plainClient, tokens, "/api/accounting/{unclosed", "accounting-service", SCOPE);
            assertThat(malformedPathClient.fetchEconomicOutcome(
                    TestOrganizations.TEST_ORGANIZATION, course, student, attempt)).isEmpty();

            GatewayEconomicOutcomeClient missingVarPathClient = new GatewayEconomicOutcomeClient(
                    plainClient, tokens, "/api/accounting/{courseId}/{studentId}/{attemptId}/{extra}",
                    "accounting-service", SCOPE);
            assertThat(missingVarPathClient.fetchEconomicOutcome(
                    TestOrganizations.TEST_ORGANIZATION, course, student, attempt)).isEmpty();

            when(tokens.tokenFor("accounting-service", SCOPE, TestOrganizations.TEST_ORGANIZATION))
                    .thenThrow(new IllegalStateException("sensitive-token-state"));
            assertThat(fetch()).isEmpty();

            Mockito.reset(tokens);
            when(tokens.tokenFor("accounting-service", SCOPE, TestOrganizations.TEST_ORGANIZATION))
                    .thenReturn("org-token");
            server.expect(requestTo(url())).andRespond(request -> {
                throw new IllegalStateException("sensitive-transport-body");
            });
            assertThat(fetch()).isEmpty();
            server.verify();

            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .anyMatch(msg -> msg.contains("ACCOUNTING_ECONOMIC_OUTCOME_UNAVAILABLE")
                            && msg.contains("attemptId=" + attempt)
                            && msg.contains("reason=unexpected_error")
                            && msg.contains("type=IllegalArgumentException"))
                    .anyMatch(msg -> msg.contains("ACCOUNTING_ECONOMIC_OUTCOME_UNAVAILABLE")
                            && msg.contains("attemptId=" + attempt)
                            && msg.contains("reason=unexpected_error")
                            && msg.contains("type=IllegalStateException"))
                    .noneMatch(msg -> msg.contains("sensitive-token-state")
                            || msg.contains("sensitive-transport-body"));
        } finally {
            detachAppender(appender);
        }
    }

    private static ListAppender<ILoggingEvent> attachAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(GatewayEconomicOutcomeClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void detachAppender(ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(GatewayEconomicOutcomeClient.class);
        logger.detachAppender(appender);
        appender.stop();
    }
}

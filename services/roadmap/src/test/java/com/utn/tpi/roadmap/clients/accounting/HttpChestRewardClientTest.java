package com.utn.tpi.roadmap.clients.accounting;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP del crédito del cofre (tpi-accounting#417). */
class HttpChestRewardClientTest {

    private static final UUID ORGANIZATION = UUID.fromString("aaaaaaaa-0000-4000-8000-000000000001");

    private static final UUID COHORT = UUID.fromString("cccccccc-0000-4000-8000-000000000001");

    private static final UUID STUDENT = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final UUID ATTEMPT = UUID.fromString("dddddddd-0000-4000-8000-000000000001");

    private static final String URL = "http://gateway/api/accounting/courses/" + COHORT
            + "/chest-rewards?organization_id=" + ORGANIZATION;

    private static final ChestRewardCredit CREDIT =
            new ChestRewardCredit(ORGANIZATION, COHORT, STUDENT, ATTEMPT, new BigDecimal("2"));

    private static final String RECEIPT = """
            {"status":"%s","ledger_entry_id":"ledger-1","attempt_id":"%s","student_id":"%s","course_id":"%s",
             "amount":2.00,"balance_after":7.00,"credited_at":"2026-11-01T12:00:00Z"}
            """;

    private MockRestServiceServer server;

    private HttpChestRewardClient client;

    /** Scope y audience con los que se pidió el último token. */
    private String[] requestedToken;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        requestedToken = new String[2];
        client = new HttpChestRewardClient(builder.build(), properties(), target -> {
            requestedToken[0] = target.audience();
            requestedToken[1] = target.scope();
            return "technical-token";
        });
    }

    private static ChestRewardProperties properties() {
        return new ChestRewardProperties("http://gateway", "/api/accounting/courses/{courseId}/chest-rewards",
                Duration.ofSeconds(3), new ChestRewardProperties.Token("accounting-service", "accounting.reward.write"),
                ClientMode.HTTP);
    }

    private static String receipt(String status) {
        return RECEIPT.formatted(status, ATTEMPT, STUDENT, COHORT);
    }

    private static String error(String code) {
        return "{\"error\":\"" + code + "\",\"message\":\"m\",\"path\":\"p\",\"request_id\":\"req-1\"}";
    }

    @Nested
    @DisplayName("cuando Accounting acredita")
    class Credited {

        @Test
        @DisplayName("envía el contrato en snake_case, con la organización por query y el token del scope propio")
        void sendsTheContract() {
            server.expect(requestTo(URL))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.student_id").value(STUDENT.toString()))
                    .andExpect(jsonPath("$.attempt_id").value(ATTEMPT.toString()))
                    .andExpect(jsonPath("$.amount").value(2))
                    .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                            .body(receipt("APPLIED")));

            ChestRewardReceipt receipt = client.credit(CREDIT);

            assertThat(receipt.ledgerEntryId()).isEqualTo("ledger-1");
            assertThat(receipt.amount()).isEqualByComparingTo("2");
            assertThat(receipt.balanceAfter()).isEqualByComparingTo("7");
            assertThat(requestedToken).containsExactly("accounting-service", "accounting.reward.write");
            server.verify();
        }

        @Test
        @DisplayName("un 200 ALREADY_APPLIED es éxito y devuelve el asiento original")
        void alreadyAppliedIsSuccess() {
            server.expect(requestTo(URL))
                    .andRespond(withSuccess(receipt("ALREADY_APPLIED"), MediaType.APPLICATION_JSON));

            assertThat(client.credit(CREDIT).ledgerEntryId()).isEqualTo("ledger-1");
        }
    }

    @Nested
    @DisplayName("rechazos definitivos")
    class Rejected {

        @Test
        void amountTooLargeIsFinal() {
            String code = "ACCOUNTING_CHEST_REWARD_AMOUNT_TOO_LARGE";
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_JSON).body(error(code)));
            assertThatExceptionOfType(ChestRewardRejectedException.class)
                    .isThrownBy(() -> client.credit(CREDIT))
                    .satisfies(rejected -> assertThat(rejected.errorCode()).isEqualTo(code));
            server.verify();
        }

        @ParameterizedTest
        @ValueSource(strings = {"ACCOUNTING_ACCOUNT_INACTIVE", "ACCOUNTING_CHEST_ATTEMPT_CONFLICT"})
        @DisplayName("un 409 con código propio no se reintenta y conserva el código")
        void conflictIsFinal(String code) {
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_JSON).body(error(code)));

            assertThatExceptionOfType(ChestRewardRejectedException.class)
                    .isThrownBy(() -> client.credit(CREDIT))
                    .satisfies(rejected -> {
                        assertThat(rejected.errorCode()).isEqualTo(code);
                        assertThat(rejected.getMessage()).contains("req-1", ATTEMPT.toString());
                    });
        }

        @Test
        @DisplayName("un 404 de cuenta inexistente es definitivo")
        void missingAccountIsFinal() {
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON).body(error("ACCOUNTING_ACCOUNT_NOT_FOUND")));

            assertThatExceptionOfType(ChestRewardRejectedException.class).isThrownBy(() -> client.credit(CREDIT));
        }

        @Test
        @DisplayName("un 400 es definitivo aunque no traiga código")
        void badRequestIsFinal() {
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

            assertThatExceptionOfType(ChestRewardRejectedException.class)
                    .isThrownBy(() -> client.credit(CREDIT))
                    .satisfies(rejected -> assertThat(rejected.errorCode()).isNull());
        }
    }

    @Nested
    @DisplayName("fallas que dejan el premio pendiente")
    class Retryable {

        @ParameterizedTest
        @ValueSource(strings = {"APPLIED", "ALREADY_APPLIED"})
        void balanceOverflowCanRetryTheSameAttempt(String eventualStatus) {
            server.expect(requestTo(URL))
                    .andExpect(content().json("{\"attempt_id\":\"" + ATTEMPT + "\",\"amount\":2}"))
                    .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(error("ACCOUNTING_CHEST_REWARD_BALANCE_OVERFLOW")));
            server.expect(requestTo(URL))
                    .andExpect(content().json("{\"attempt_id\":\"" + ATTEMPT + "\",\"amount\":2}"))
                    .andRespond(withSuccess(receipt(eventualStatus), MediaType.APPLICATION_JSON));
            assertThatExceptionOfType(ChestRewardUnavailableException.class)
                    .isThrownBy(() -> client.credit(CREDIT));
            assertThat(client.credit(CREDIT).ledgerEntryId()).isEqualTo("ledger-1");
            server.verify();
        }

        @ParameterizedTest
        @ValueSource(ints = {401, 403, 408, 429, 500, 503})
        @DisplayName("credenciales, permisos y fallas transitorias se reintentan")
        void statusesToRetry(int status) {
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

            assertThatExceptionOfType(ChestRewardUnavailableException.class).isThrownBy(() -> client.credit(CREDIT));
        }

        @Test
        @DisplayName("un 404 sin código de Accounting puede venir del Gateway y se reintenta")
        void foreignNotFoundIsRetried() {
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

            assertThatExceptionOfType(ChestRewardUnavailableException.class).isThrownBy(() -> client.credit(CREDIT));
        }

        @Test
        @DisplayName("un 409 con otro código no se toma como rechazo del premio")
        void unknownConflictIsRetried() {
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_JSON).body(error("SOMETHING_ELSE")));

            assertThatExceptionOfType(ChestRewardUnavailableException.class).isThrownBy(() -> client.credit(CREDIT));
        }

        @Test
        @DisplayName("un timeout no confirma nada")
        void transportFailureIsRetried() {
            server.expect(requestTo(URL)).andRespond(withException(new IOException("timeout")));

            assertThatExceptionOfType(ChestRewardUnavailableException.class)
                    .isThrownBy(() -> client.credit(CREDIT))
                    .withMessageContaining(ATTEMPT.toString());
        }

        @Test
        @DisplayName("una respuesta sin el asiento no confirma el crédito")
        void incompleteResponseIsRetried() {
            server.expect(requestTo(URL)).andRespond(withSuccess("{\"status\":\"APPLIED\",\"amount\":2}",
                    MediaType.APPLICATION_JSON));

            assertThatExceptionOfType(ChestRewardUnavailableException.class).isThrownBy(() -> client.credit(CREDIT));
        }

        @Test
        @DisplayName("sin token no llama a Accounting y el premio sigue pendiente")
        void missingTokenDoesNotCall() {
            HttpChestRewardClient withoutToken = new HttpChestRewardClient(RestClient.builder().build(), properties(),
                    target -> {
                        throw new TechnicalTokenUnavailableException("sin grant");
                    });

            assertThatExceptionOfType(ChestRewardUnavailableException.class)
                    .isThrownBy(() -> withoutToken.credit(CREDIT));
        }
    }
}

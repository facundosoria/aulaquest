package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.configs.AccountingClientProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link HttpBankHoldQueryClient}. The token comes from a stub
 * {@link ServiceTokenProvider} through the real
 * {@link ServiceTokenBearerInterceptor} bound to the Accounting destination
 * (US-5193 T09).
 */
class HttpBankHoldQueryClientTest {

    private static final String HOLD_ID = "4c6591f7-e766-453b-a68d-d8f6d2f247df";
    private static final String EXPECTED_URI = "/api/accounting/holds/" + HOLD_ID
            + "?organization_id=" + TestOrganizations.ORG_A;
    private static final String AUDIENCE = ServiceTokenProperties.DEFAULT_ACCOUNTING_AUDIENCE;
    private static final String SCOPE = ServiceTokenProperties.DEFAULT_ACCOUNTING_SCOPE;
    private static final String FIRST_TOKEN = "first-accounting-token";
    private static final String SECOND_TOKEN = "second-accounting-token";
    private static final String PENDING_HOLD = """
            {
              "holdId": "4c6591f7-e766-453b-a68d-d8f6d2f247df",
              "orderId": "1",
              "orderType": "DIRECT_PURCHASE",
              "amount": 100,
              "status": "PENDING"
            }
            """;

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final AtomicReference<String> requestedUri = new AtomicReference<>();
    private final AtomicReference<String> principalType = new AtomicReference<>();
    private final AtomicReference<String> serviceId = new AtomicReference<>();
    private final AtomicReference<String> serviceScopes = new AtomicReference<>();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(FIRST_TOKEN, SECOND_TOKEN);
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/accounting/holds", exchange -> {
            requestedUri.set(exchange.getRequestURI().toString());
            authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            principalType.set(exchange.getRequestHeaders().getFirst("X-Principal-Type"));
            serviceId.set(exchange.getRequestHeaders().getFirst("X-Service-Id"));
            serviceScopes.set(exchange.getRequestHeaders().getFirst("X-Service-Scopes"));
            Reply reply = replies.size() > 1 ? replies.poll() : replies.peek();
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    @DisplayName("Given Accounting answers 200 COMMITTED in camelCase, then DTO is returned with the Accounting token "
            + "and no reserved headers")
    void getHoldStatus_success_withServiceToken_camelCase() {
        respond(200, """
                {
                    "holdId": "4c6591f7-e766-453b-a68d-d8f6d2f247df",
                    "orderId": "order-123",
                    "orderType": "MARKET_PURCHASE",
                    "amount": 150.00,
                    "status": "COMMITTED",
                    "expiresAt": "2026-10-05T00:00:00Z",
                    "releaseReason": null
                }
                """);

        BankHoldStatusResponseDto result = buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.holdId()).isEqualTo(HOLD_ID);
        assertThat(result.orderId()).isEqualTo("order-123");
        assertThat(result.orderType()).isEqualTo("MARKET_PURCHASE");
        assertThat(result.status()).isEqualTo(BankHoldStatus.COMMITTED);
        assertThat(result.amount()).isEqualByComparingTo(new BigDecimal("150.00"));
        assertThat(requestedUri.get()).isEqualTo(EXPECTED_URI);
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
        assertThat(principalType.get()).isNull();
        assertThat(serviceId.get()).isNull();
        assertThat(serviceScopes.get()).isNull();
        TokenStubs.token(verify(provider), AUDIENCE, SCOPE);
    }

    @Test
    @DisplayName("Given Accounting answers 200 RELEASED in snake_case, then DTO is correctly deserialized")
    void getHoldStatus_success_snakeCase() {
        respond(200, """
                {
                    "hold_id": "4c6591f7-e766-453b-a68d-d8f6d2f247df",
                    "order_id": "order-456",
                    "order_type": "DIRECT_PURCHASE",
                    "amount": 250.00,
                    "status": "RELEASED",
                    "expires_at": "2026-10-06T12:00:00Z",
                    "release_reason": "AUCTION_LOST"
                }
                """);

        BankHoldStatusResponseDto result = buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.holdId()).isEqualTo(HOLD_ID);
        assertThat(result.orderId()).isEqualTo("order-456");
        assertThat(result.orderType()).isEqualTo("DIRECT_PURCHASE");
        assertThat(result.status()).isEqualTo(BankHoldStatus.RELEASED);
        assertThat(result.amount()).isEqualByComparingTo(new BigDecimal("250.00"));
        assertThat(result.releaseReason()).isEqualTo("AUCTION_LOST");
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
    }

    @Test
    @DisplayName("Given no organization, then the Accounting request is rejected before HTTP")
    void getHoldStatus_withoutOrganization_failsClosed() {
        assertThatThrownBy(() -> buildClient().getHoldStatus(HOLD_ID, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("organizationId must not be null");
        assertThat(requestedUri.get()).isNull();
        assertThat(authorizations).isEmpty();
    }

    @Test
    @DisplayName("Given app.accounting.url overrides the base URL, then the query reaches that host with the "
            + "Accounting token")
    void getHoldStatus_baseUrlOverride_keepsTheToken() throws IOException {
        respond(200, PENDING_HOLD);
        RestClient unreachableGateway = RestClient.builder().baseUrl("http://localhost:" + closedPort()).build();

        HttpBankHoldQueryClient client = new HttpBankHoldQueryClient(unreachableGateway, properties(),
                "http://localhost:" + server.getAddress().getPort(), interceptor());

        assertThat(client.getHoldStatus(HOLD_ID, TestOrganizations.ORG_A).status()).isEqualTo(BankHoldStatus.PENDING);
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
    }

    @Test
    @DisplayName("Given Accounting answers 401, then the shared provider has nothing to invalidate: the request "
            + "is not retried and the hold is unavailable")
    void getHoldStatus_unauthorizedOnce_isNotRetried() {
        respond(401, "{\"error\": \"UNAUTHORIZED\"}");
        respond(200, PENDING_HOLD);

        assertThatThrownBy(() -> buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class);
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
    }

    @ParameterizedTest(name = "status {0}: {1} request(s)")
    @CsvSource({"401, 1", "403, 1"})
    @DisplayName("Given Accounting rejects the token, then it is never retried and BankHoldUnavailableException is "
            + "thrown")
    void getHoldStatus_rejectedToken_throwsBankHoldUnavailableException(int status, int requests) {
        respond(status, "{}");

        assertThatThrownBy(() -> buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class)
                .hasMessageContaining(HOLD_ID)
                .hasMessageContaining("APP_CLIENT_SECRET")
                .hasMessageContaining("market.service-token.accounting-scope")
                .hasMessageNotContaining(SCOPE)
                .hasMessageNotContaining(FIRST_TOKEN);
        assertThat(authorizations).hasSize(requests);
    }

    @Test
    @DisplayName("Given no service token can be obtained, then no request reaches Accounting and "
            + "BankHoldUnavailableException keeps the cause")
    void getHoldStatus_tokenUnavailable_throwsBankHoldUnavailableException() {
        ServiceTokenUnavailableException cause = new ServiceTokenUnavailableException("Service token unavailable");
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenThrow(cause);
        respond(200, PENDING_HOLD);

        assertThatThrownBy(() -> buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class)
                .hasMessageContaining(HOLD_ID)
                .hasCause(cause);
        assertThat(authorizations).isEmpty();
    }

    @Test
    @DisplayName("Given a null token interceptor, constructor throws NullPointerException")
    void constructor_nullTokenInterceptor_throwsNullPointerException() {
        RestClient gatewayClient = RestClient.builder().baseUrl("http://localhost:1").build();

        assertThatThrownBy(() -> new HttpBankHoldQueryClient(gatewayClient, properties(), null, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("tokenInterceptor must not be null");
    }

    @Test
    @DisplayName("Given Accounting returns 404, BankHoldNotFoundException is thrown")
    void getHoldStatus_notFound_throwsBankHoldNotFoundException() {
        respond(404, "{\"error\": \"HOLD_NOT_FOUND\"}");

        assertThatThrownBy(() -> buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldNotFoundException.class)
                .hasMessageContaining(HOLD_ID);
    }

    @Test
    @DisplayName("Given Accounting returns 500, BankHoldUnavailableException is thrown")
    void getHoldStatus_serverError_throwsBankHoldUnavailableException() {
        respond(500, "{\"error\": \"INTERNAL_ERROR\"}");

        assertThatThrownBy(() -> buildClient().getHoldStatus(HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class)
                .hasMessageContaining(HOLD_ID);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Given null or blank holdId, IllegalArgumentException is thrown")
    void getHoldStatus_nullOrBlankHoldId_throwsIllegalArgumentException(String invalidHoldId) {
        HttpBankHoldQueryClient client = buildClient();

        assertThatThrownBy(() -> client.getHoldStatus(invalidHoldId, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Given Accounting answers 200 PENDING for order lookup, then DTO is returned with the Accounting token")
    void getHoldByOrder_success_withServiceToken() {
        respond(200, """
                {
                    "hold_id": "4c6591f7-e766-453b-a68d-d8f6d2f247df",
                    "order_id": "order-123",
                    "order_type": "DIRECT_PURCHASE",
                    "amount": 100.00,
                    "status": "PENDING",
                    "expires_at": "2026-10-06T12:00:00Z",
                    "release_reason": null
                }
                """);

        BankHoldStatusResponseDto result = buildClient().getHoldByOrder(
                "course-1", "usr-1", "order-123", TestOrganizations.ORG_A);

        assertThat(result.holdId()).isEqualTo(HOLD_ID);
        assertThat(result.orderId()).isEqualTo("order-123");
        assertThat(result.status()).isEqualTo(BankHoldStatus.PENDING);
        assertThat(result.amount()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(requestedUri.get()).isEqualTo("/api/accounting/holds?course_id=course-1&student_id=usr-1&order_id=order-123");
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
    }

    @Test
    @DisplayName("Given Accounting returns 404 for order lookup, BankHoldNotFoundException is thrown")
    void getHoldByOrder_notFound_throwsBankHoldNotFoundException() {
        respond(404, "{\"error\": \"HOLD_NOT_FOUND\"}");

        assertThatThrownBy(() -> buildClient().getHoldByOrder(
                "course-1", "usr-1", "order-123", TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldNotFoundException.class)
                .hasMessageContaining("order-123");
    }

    @Test
    @DisplayName("Given Accounting returns 500 for order lookup, BankHoldUnavailableException is thrown")
    void getHoldByOrder_serverError_throwsBankHoldUnavailableException() {
        respond(500, "{\"error\": \"INTERNAL_ERROR\"}");

        assertThatThrownBy(() -> buildClient().getHoldByOrder(
                "course-1", "usr-1", "order-123", TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class)
                .hasMessageContaining("order-123");
    }

    @Test
    @DisplayName("Given invalid parameters for order lookup, IllegalArgumentException or NullPointerException is thrown")
    void getHoldByOrder_invalidArguments_failClosed() {
        HttpBankHoldQueryClient client = buildClient();

        assertThatThrownBy(() -> client.getHoldByOrder(null, "usr-1", "order-123", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldByOrder("course-1", "", "order-123", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldByOrder("course-1", "usr-1", "   ", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldByOrder("course-1", "usr-1", "order-123", null))
                .isInstanceOf(NullPointerException.class);
    }

    private HttpBankHoldQueryClient buildClient() {
        String serverUrl = "http://localhost:" + server.getAddress().getPort();
        RestClient gatewayClient = RestClient.builder().baseUrl(serverUrl).build();
        return new HttpBankHoldQueryClient(gatewayClient, properties(), null, interceptor());
    }

    private static AccountingClientProperties properties() {
        AccountingClientProperties properties = new AccountingClientProperties();
        properties.setConnectTimeoutMs(1000);
        properties.setReadTimeoutMs(1000);
        return properties;
    }

    private ServiceTokenBearerInterceptor interceptor() {
        return new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /**
     * Queues one answer; the last queued answer repeats for every later request.
     */
    private void respond(int status, String body) {
        replies.add(new Reply(status, body));
    }

    private record Reply(int status, String body) { }
}

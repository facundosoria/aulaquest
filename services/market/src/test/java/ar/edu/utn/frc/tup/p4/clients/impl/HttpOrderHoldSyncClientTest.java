package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.AccountingClientProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("HttpOrderHoldSyncClient: synchronous order hold operations over HTTP")
class HttpOrderHoldSyncClientTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String AUDIENCE = ServiceTokenProperties.DEFAULT_ACCOUNTING_AUDIENCE;
    private static final String WRITE_SCOPE = ServiceTokenProperties.DEFAULT_ACCOUNTING_WRITE_SCOPE;
    private static final String TOKEN = "test-accounting-write-token";

    private static final UUID ORDER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID REQUEST_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID HOLD_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String COURSE_ID = "crs-prog4";
    private static final String STUDENT_ID = "usr-stu-1";

    private record RecordedRequest(String path, String method, String auth, String orgId, String body) {}
    private record ServerReply(int status, String body, long delayMs) {
        ServerReply(int status, String body) {
            this(status, body, 0);
        }
    }

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
    private final Queue<ServerReply> replies = new ConcurrentLinkedQueue<>();
    private final List<RecordedRequest> recordedRequests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private ExecutorService serverExecutor;
    private HttpOrderHoldSyncClient client;

    @BeforeEach
    void setUp() throws IOException {
        when(TokenStubs.token(provider, AUDIENCE, WRITE_SCOPE)).thenReturn(TOKEN);

        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        serverExecutor = Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.createContext("/api/accounting", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            String org = exchange.getRequestHeaders().getFirst("X-Organization-Id");
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recordedRequests.add(new RecordedRequest(path, method, auth, org, body));

            ServerReply reply = replies.poll();
            if (reply == null) {
                reply = new ServerReply(404, "{\"error\":\"ROUTE_NOT_FOUND\"}");
            }
            if (reply.delayMs() > 0) {
                try {
                    Thread.sleep(reply.delayMs());
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        AccountingClientProperties properties = new AccountingClientProperties();
        properties.setConnectTimeoutMs(500);
        properties.setReadTimeoutMs(500);

        ClientHttpRequestInterceptor interceptor = new ServiceTokenBearerInterceptor(provider, AUDIENCE, WRITE_SCOPE);
        RestClient restClient = RestClient.builder().build();

        client = new HttpOrderHoldSyncClient(
                restClient,
                properties,
                "http://localhost:" + server.getAddress().getPort(),
                interceptor);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (serverExecutor != null) {
            serverExecutor.shutdownNow();
        }
    }

    @Test
    @DisplayName("201 Created on createHold returns Granted with hold_id, expires_at and amount")
    void createHold_returnsGrantedOn201() {
        String successJson = """
                {
                  "hold_id": "%s",
                  "order_id": "%s",
                  "order_type": "DIRECT_PURCHASE",
                  "status": "PENDING",
                  "amount": 15,
                  "expires_at": "2026-11-15T12:00:00Z",
                  "student_id": "%s",
                  "course_id": "%s"
                }
                """.formatted(HOLD_ID, ORDER_ID, STUDENT_ID, COURSE_ID);
        replies.add(new ServerReply(201, successJson));

        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                TestOrganizations.ORG_A, COURSE_ID, REQUEST_ID, STUDENT_ID, ORDER_ID, BigDecimal.valueOf(15));

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Granted.class);
        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) result;
        assertThat(granted.holdId()).isEqualTo(HOLD_ID);
        assertThat(granted.amount()).isEqualByComparingTo(BigDecimal.valueOf(15));
        assertThat(granted.expiresAt()).isEqualTo(Instant.parse("2026-11-15T12:00:00Z"));

        assertThat(recordedRequests).hasSize(1);
        RecordedRequest req = recordedRequests.get(0);
        assertThat(req.path()).isEqualTo("/api/accounting/courses/" + COURSE_ID + "/coin-holds");
        assertThat(req.method()).isEqualTo("POST");
        assertThat(req.auth()).isEqualTo("Bearer " + TOKEN);
        assertThat(req.orgId()).isEqualTo(TestOrganizations.ORG_A.toString());
    }

    @Test
    @DisplayName("200 OK replay on createHold returns Granted with hold_id, expires_at and amount")
    void createHold_returnsGrantedOn200Replay() {
        String replayJson = """
                {
                  "hold_id": "%s",
                  "order_id": "%s",
                  "order_type": "DIRECT_PURCHASE",
                  "status": "PENDING",
                  "amount": 10,
                  "expires_at": "2026-11-15T12:00:00Z",
                  "student_id": "%s",
                  "course_id": "%s"
                }
                """.formatted(HOLD_ID, ORDER_ID, STUDENT_ID, COURSE_ID);
        replies.add(new ServerReply(200, replayJson));

        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                TestOrganizations.ORG_A, COURSE_ID, REQUEST_ID, STUDENT_ID, ORDER_ID, BigDecimal.TEN);

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Granted.class);
        OrderHoldResult.Granted granted = (OrderHoldResult.Granted) result;
        assertThat(granted.holdId()).isEqualTo(HOLD_ID);
    }

    @Test
    @DisplayName("200 OK on confirmHold returns Confirmed with hold_id and amount")
    void confirmHold_returnsConfirmedOn200() {
        String confirmJson = """
                {
                  "hold_id": "%s",
                  "order_id": "%s",
                  "order_type": "DIRECT_PURCHASE",
                  "status": "COMMITTED",
                  "amount": 25,
                  "student_id": "%s",
                  "course_id": "%s"
                }
                """.formatted(HOLD_ID, ORDER_ID, STUDENT_ID, COURSE_ID);
        replies.add(new ServerReply(200, confirmJson));

        OrderHoldConfirmRequest request = new OrderHoldConfirmRequest(
                TestOrganizations.ORG_A, HOLD_ID, REQUEST_ID, "CONFIRMED");

        OrderHoldResult result = client.confirmHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Confirmed.class);
        OrderHoldResult.Confirmed confirmed = (OrderHoldResult.Confirmed) result;
        assertThat(confirmed.holdId()).isEqualTo(HOLD_ID);
        assertThat(confirmed.amount()).isEqualByComparingTo(BigDecimal.valueOf(25));

        assertThat(recordedRequests).hasSize(1);
        RecordedRequest req = recordedRequests.get(0);
        assertThat(req.path()).isEqualTo("/api/accounting/holds/" + HOLD_ID + "/confirm");
        assertThat(req.method()).isEqualTo("POST");
    }

    @ParameterizedTest(name = "HTTP {0} with error {1} returns Rejected without retry")
    @CsvSource({
            "409, INSUFFICIENT_BALANCE, Student balance is too low",
            "409, HOLD_ALREADY_EXISTS, Order already has a hold",
            "409, INVALID_HOLD_STATE, Hold is already expired or resolved",
            "409, ACCOUNT_INACTIVE, Account is deactivated",
            "404, HOLD_NOT_FOUND, Hold not found",
            "404, ACCOUNT_NOT_FOUND, Student account not found",
            "422, INVALID_AMOUNT, Amount must be positive",
            "422, INVALID_ORDER_TYPE, Order type must be DIRECT_PURCHASE",
            "422, INVALID_TTL, Expiration out of bounds",
            "400, MALFORMED_COMMAND, Missing required field"
    })
    void createHold_returnsRejectedForEachContractError_withoutRetry(int httpStatus, String reason, String message) {
        String errorJson = """
                {
                  "type": "about:blank",
                  "title": "Error",
                  "status": %d,
                  "detail": "%s",
                  "error": "%s",
                  "message": "%s"
                }
                """.formatted(httpStatus, message, reason, message);
        replies.add(new ServerReply(httpStatus, errorJson));

        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                TestOrganizations.ORG_A, COURSE_ID, REQUEST_ID, STUDENT_ID, ORDER_ID, BigDecimal.TEN);

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Rejected.class);
        OrderHoldResult.Rejected rejected = (OrderHoldResult.Rejected) result;
        assertThat(rejected.reason()).isEqualTo(reason);
        assertThat(rejected.message()).isEqualTo(message);

        // Crucial: business rejection is NOT retried!
        assertThat(recordedRequests).hasSize(1);
    }

    @Test
    @DisplayName("Single retry on UNKNOWN 500 reusing the exact same request_id succeeds when retry returns 201")
    void createHold_singleRetryReusesSameRequestId_andSucceeds() throws Exception {
        replies.add(new ServerReply(500, "{\"message\":\"Internal error\"}"));
        String successJson = """
                {
                  "hold_id": "%s",
                  "order_id": "%s",
                  "order_type": "DIRECT_PURCHASE",
                  "status": "PENDING",
                  "amount": 10,
                  "expires_at": "2026-11-15T12:00:00Z",
                  "student_id": "%s",
                  "course_id": "%s"
                }
                """.formatted(HOLD_ID, ORDER_ID, STUDENT_ID, COURSE_ID);
        replies.add(new ServerReply(201, successJson));

        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                TestOrganizations.ORG_A, COURSE_ID, REQUEST_ID, STUDENT_ID, ORDER_ID, BigDecimal.TEN);

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Granted.class);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(recordedRequests).hasSize(2));

        JsonNode body1 = JSON.readTree(recordedRequests.get(0).body());
        JsonNode body2 = JSON.readTree(recordedRequests.get(1).body());
        assertThat(body1.path("request_id").asText()).isEqualTo(REQUEST_ID.toString());
        assertThat(body2.path("request_id").asText()).isEqualTo(REQUEST_ID.toString());
    }

    @Test
    @DisplayName("When both attempts return 500, createHold returns UNKNOWN after exactly 1 retry")
    void createHold_returnsUnknownWhenBothAttemptsFail500() {
        replies.add(new ServerReply(500, "{\"message\":\"Internal error\"}"));
        replies.add(new ServerReply(503, "{\"message\":\"Service unavailable\"}"));

        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                TestOrganizations.ORG_A, COURSE_ID, REQUEST_ID, STUDENT_ID, ORDER_ID, BigDecimal.TEN);

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Unknown.class);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(recordedRequests).hasSize(2));
    }

    @Test
    @DisplayName("Timeout causes UNKNOWN and is retried once")
    void createHold_timeoutIsRetriedOnceAndReturnsUnknown() {
        // Delays longer than readTimeoutMs (500ms)
        replies.add(new ServerReply(200, "{}", 1000));
        replies.add(new ServerReply(200, "{}", 1000));

        OrderHoldCreateRequest request = new OrderHoldCreateRequest(
                TestOrganizations.ORG_A, COURSE_ID, REQUEST_ID, STUDENT_ID, ORDER_ID, BigDecimal.TEN);

        OrderHoldResult result = client.createHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Unknown.class);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(recordedRequests).hasSize(2));
        assertThat(recordedRequests.get(0).body()).contains(REQUEST_ID.toString());
        assertThat(recordedRequests.get(1).body()).contains(REQUEST_ID.toString());
    }

    @Test
    @DisplayName("Timeout causes UNKNOWN and is retried once on confirmHold")
    void confirmHold_timeoutIsRetriedOnceAndReturnsUnknown() {
        // Delays longer than readTimeoutMs (500ms)
        replies.add(new ServerReply(200, "{}", 1000));
        replies.add(new ServerReply(200, "{}", 1000));

        OrderHoldConfirmRequest request = new OrderHoldConfirmRequest(TestOrganizations.ORG_A, HOLD_ID, REQUEST_ID);

        OrderHoldResult result = client.confirmHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Unknown.class);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(recordedRequests).hasSize(2));
        assertThat(recordedRequests.get(0).body()).contains(REQUEST_ID.toString());
        assertThat(recordedRequests.get(1).body()).contains(REQUEST_ID.toString());
    }

    @Test
    @DisplayName("confirmHold single retry on 500 reuses the same request_id and succeeds")
    void confirmHold_singleRetryReusesSameRequestId_andSucceeds() throws Exception {
        replies.add(new ServerReply(500, "{\"message\":\"Internal error\"}"));
        String successJson = """
                {
                  "hold_id": "%s",
                  "order_id": "%s",
                  "order_type": "DIRECT_PURCHASE",
                  "status": "COMMITTED",
                  "amount": 10,
                  "student_id": "%s",
                  "course_id": "%s"
                }
                """.formatted(HOLD_ID, ORDER_ID, STUDENT_ID, COURSE_ID);
        replies.add(new ServerReply(200, successJson));

        OrderHoldConfirmRequest request = new OrderHoldConfirmRequest(TestOrganizations.ORG_A, HOLD_ID, REQUEST_ID);

        OrderHoldResult result = client.confirmHold(request);

        assertThat(result).isInstanceOf(OrderHoldResult.Confirmed.class);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(recordedRequests).hasSize(2));

        JsonNode body1 = JSON.readTree(recordedRequests.get(0).body());
        JsonNode body2 = JSON.readTree(recordedRequests.get(1).body());
        assertThat(body1.path("request_id").asText()).isEqualTo(REQUEST_ID.toString());
        assertThat(body2.path("request_id").asText()).isEqualTo(REQUEST_ID.toString());
    }
}

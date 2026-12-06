package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureConstants;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link HttpLlmCreditMarketClient} covering all 7 contract operations,
 * error code mappings, mandatory headers, traceparent propagation and timeout/failure handling.
 */
class HttpLlmCreditMarketClientTest {

    private static final String AUDIENCE = "llm-service";
    private static final String SCOPE = "credit-market";
    private static final String TOKEN = "llm-test-token";
    private static final String BASE_PATH = "/api/llm/internal/v1/credit-market";
    private static final String COHORT_ID = "cohort-100";
    private static final String OFFER_REF = "10";
    private static final int CREDITS_QTY = 100_000;

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final List<String> requestIds = new CopyOnWriteArrayList<>();
    private final List<String> traceparents = new CopyOnWriteArrayList<>();
    private final AtomicReference<String> requestedUri = new AtomicReference<>();
    private final AtomicReference<String> requestMethod = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();

    private HttpServer server;
    private int port;

    @BeforeEach
    void startServer() throws IOException {
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(TOKEN);
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        port = server.getAddress().getPort();
        server.createContext(BASE_PATH, exchange -> {
            requestedUri.set(exchange.getRequestURI().toString());
            requestMethod.set(exchange.getRequestMethod());
            authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            requestIds.add(exchange.getRequestHeaders().getFirst("X-Request-Id"));
            traceparents.add(exchange.getRequestHeaders().getFirst("traceparent"));

            byte[] input = exchange.getRequestBody().readAllBytes();
            requestBody.set(new String(input, StandardCharsets.UTF_8));

            Reply reply = !replies.isEmpty() ? replies.poll() : null;
            byte[] bytes = reply != null ? reply.body().getBytes(StandardCharsets.UTF_8) : new byte[0];
            int status = reply != null ? reply.status() : 200;
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        RequestContextHolder.resetRequestAttributes();
        server.stop(0);
    }

    private HttpLlmCreditMarketClient buildClient() {
        return buildClient(2000, 3000);
    }

    private HttpLlmCreditMarketClient buildClient(long connectTimeoutMs, long readTimeoutMs) {
        RestClient gatewayRestClient = RestClient.builder().baseUrl("http://localhost:" + port).build();
        ServiceTokenBearerInterceptor tokenInterceptor =
                new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
        return new HttpLlmCreditMarketClient(
                gatewayRestClient,
                tokenInterceptor,
                BASE_PATH,
                connectTimeoutMs,
                readTimeoutMs,
                "http://localhost:" + port,
                new ObjectMapper()
        );
    }

    private void respond(int status, String body) {
        replies.add(new Reply(status, body));
    }

    @Test
    @DisplayName("linkPool sends POST /pools/link with valid body, headers and returns LlmPoolDto")
    void linkPool_success() {
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "capacity_pool_id": "99999999-9999-9999-9999-999999999999",
                    "state": "OPEN",
                    "version": 1,
                    "credits_policy": "CREDITS_V1",
                    "allocated_credits": 1000000,
                    "available_credits": 1000000,
                    "reserved_credits": 0,
                    "restricted_credits": 0,
                    "delivered_credits": 0,
                    "package_credits": 100000,
                    "packages_available": 10
                }
                """);

        LlmPoolDto pool = buildClient().linkPool(TestOrganizations.ORG_A, COHORT_ID, OFFER_REF, CREDITS_QTY);

        assertThat(pool).isNotNull();
        assertThat(pool.capacityPoolId()).isEqualTo(UUID.fromString("99999999-9999-9999-9999-999999999999"));
        assertThat(pool.packagesAvailable()).isEqualTo(10);
        assertThat(requestMethod.get()).isEqualTo("POST");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/pools/link");
        assertThat(requestBody.get()).contains("\"offer_id\":\"10\"", "\"credits_quantity\":100000");
        assertThat(authorizations).containsExactly("Bearer " + TOKEN);
        assertThat(requestIds.get(0)).isNotBlank();
        assertValidW3cTraceparent(traceparents.get(0));
    }

    @Test
    @DisplayName("getPool sends GET /pools/{capacityPoolId}?cohort_id= and returns LlmPoolDto")
    void getPool_success() {
        UUID poolId = UUID.randomUUID();
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "capacity_pool_id": "%s",
                    "state": "OPEN",
                    "version": 2,
                    "credits_policy": "CREDITS_V1",
                    "allocated_credits": 1000000,
                    "available_credits": 900000,
                    "reserved_credits": 100000,
                    "restricted_credits": 0,
                    "delivered_credits": 0
                }
                """.formatted(poolId));

        LlmPoolDto pool = buildClient().getPool(TestOrganizations.ORG_A, COHORT_ID, poolId);

        assertThat(pool).isNotNull();
        assertThat(pool.capacityPoolId()).isEqualTo(poolId);
        assertThat(requestMethod.get()).isEqualTo("GET");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/pools/" + poolId + "?cohort_id=" + COHORT_ID);
        assertThat(authorizations).containsExactly("Bearer " + TOKEN);
    }

    @Test
    @DisplayName("reserve sends PUT /orders/{orderId}/reservation and returns LlmOrderDto")
    void reserve_success() {
        UUID orderId = UUID.randomUUID();
        UUID poolId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "order_id": "%s",
                    "reservation_id": "%s",
                    "capacity_pool_id": "%s",
                    "organization_id": "%s",
                    "cohort_id": "%s",
                    "student_id": "%s",
                    "credits_quantity": 100000,
                    "reservation_status": "RESERVED",
                    "delivery_status": "NOT_REQUESTED",
                    "version": 1
                }
                """.formatted(orderId, reservationId, poolId, TestOrganizations.ORG_A, COHORT_ID, studentId));

        LlmReserveRequestDto req = new LlmReserveRequestDto(
                TestOrganizations.ORG_A, COHORT_ID, OFFER_REF, poolId, studentId, CREDITS_QTY);

        LlmOrderDto order = buildClient().reserve(orderId, req);

        assertThat(order).isNotNull();
        assertThat(order.orderId()).isEqualTo(orderId);
        assertThat(order.reservationStatus()).isEqualTo("RESERVED");
        assertThat(requestMethod.get()).isEqualTo("PUT");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/orders/" + orderId + "/reservation");
        assertThat(requestBody.get()).contains("\"offer_id\":\"10\"", "\"student_id\":\"" + studentId + "\"");
    }

    @Test
    @DisplayName("getOrder returns Optional.of(order) on 200, and Optional.empty() on 404 order_not_found")
    void getOrder_successAndNotFound() {
        UUID orderId = UUID.randomUUID();
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "order_id": "%s",
                    "reservation_id": "%s",
                    "reservation_status": "RESERVED",
                    "delivery_status": "NOT_REQUESTED",
                    "version": 1
                }
                """.formatted(orderId, UUID.randomUUID()));

        Optional<LlmOrderDto> result = buildClient().getOrder(TestOrganizations.ORG_A, COHORT_ID, orderId);
        assertThat(result).isPresent();
        assertThat(result.get().orderId()).isEqualTo(orderId);

        // 404 with order_not_found problem detail -> Optional.empty()
        respond(404, """
                {
                    "code": "order_not_found",
                    "retryable": false,
                    "request_id": "req-999"
                }
                """);
        Optional<LlmOrderDto> missing = buildClient().getOrder(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID());
        assertThat(missing).isEmpty();

        // 404 with context_not_found -> throws exception (not an empty order)
        respond(404, """
                {
                    "code": "context_not_found",
                    "retryable": false,
                    "request_id": "req-998"
                }
                """);
        assertThatThrownBy(() -> buildClient().getOrder(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID()))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo("context_not_found");
                    assertThat(e.getHttpStatus()).isEqualTo(404);
                });
    }

    @Test
    @DisplayName("deliver sends POST /orders/{orderId}/delivery with hold_id and returns LlmOrderDto")
    void deliver_success() {
        UUID orderId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        String holdId = "hold-xyz";
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "order_id": "%s",
                    "reservation_id": "%s",
                    "reservation_status": "DELIVERED",
                    "delivery_status": "DELIVERED",
                    "version": 2,
                    "delivery": {
                        "credits_delivered": 100000,
                        "credits_applied": 0,
                        "credits_in_use": 0,
                        "credits_remaining": 100000,
                        "backing_restricted": false
                    }
                }
                """.formatted(orderId, reservationId));

        LlmOrderDto order = buildClient().deliver(
                TestOrganizations.ORG_A, COHORT_ID, orderId, reservationId, holdId);

        assertThat(order).isNotNull();
        assertThat(order.reservationStatus()).isEqualTo("DELIVERED");
        assertThat(order.delivery()).isNotNull();
        assertThat(order.delivery().creditsDelivered()).isEqualTo(100000L);
        assertThat(requestMethod.get()).isEqualTo("POST");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/orders/" + orderId + "/delivery");
        assertThat(requestBody.get()).contains("\"hold_id\":\"hold-xyz\"");
    }

    @Test
    @DisplayName("cancel sends POST /orders/{orderId}/cancellation and returns LlmOrderDto")
    void cancel_success() {
        UUID orderId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "order_id": "%s",
                    "reservation_id": "%s",
                    "reservation_status": "CANCELLED",
                    "delivery_status": "NOT_REQUESTED",
                    "version": 2
                }
                """.formatted(orderId, reservationId));

        LlmOrderDto order = buildClient().cancel(
                TestOrganizations.ORG_A, COHORT_ID, orderId, reservationId, "hold-xyz");

        assertThat(order).isNotNull();
        assertThat(order.reservationStatus()).isEqualTo("CANCELLED");
        assertThat(requestMethod.get()).isEqualTo("POST");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/orders/" + orderId + "/cancellation");
    }

    @Test
    @DisplayName("requestClosure sends POST /pools/{id}/closure-requests and returns LlmPoolDto")
    void requestClosure_success() {
        UUID poolId = UUID.randomUUID();
        respond(200, """
                {
                    "contract_version": "b8-candidate-1",
                    "capacity_pool_id": "%s",
                    "state": "CLOSED",
                    "version": 2,
                    "credits_policy": "CREDITS_V1",
                    "allocated_credits": 1000000,
                    "available_credits": 0,
                    "reserved_credits": 0,
                    "restricted_credits": 0,
                    "delivered_credits": 0,
                    "released_credits": 1000000,
                    "commitments_pending": 0
                }
                """.formatted(poolId));

        LlmPoolDto pool = buildClient().requestClosure(TestOrganizations.ORG_A, COHORT_ID, poolId);

        assertThat(pool).isNotNull();
        assertThat(pool.state()).isEqualTo("CLOSED");
        assertThat(pool.releasedCredits()).isEqualTo(1000000L);
        assertThat(requestMethod.get()).isEqualTo("POST");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/pools/" + poolId + "/closure-requests");
    }

    @Test
    @DisplayName("closeOrder sends POST /orders/{orderId}/closure with hold_id and reason, returning 200 LlmOrderClosureResponseDto")
    void closeOrder_success() {
        UUID orderId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        String holdId = "hold-closure-123";
        respond(200, """
                {
                    "order_id": "%s",
                    "reservation_id": "%s",
                    "state": "%s",
                    "closed_at": "2026-11-06T12:00:00Z"
                }
                """.formatted(orderId, reservationId, LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED));

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                LlmOrderClosureConstants.DEFAULT_CONTRACT_VERSION,
                holdId,
                LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);

        LlmOrderClosureResponseDto response = buildClient().closeOrder(TestOrganizations.ORG_A, orderId, request);

        assertThat(response).isNotNull();
        assertThat(response.orderId()).isEqualTo(orderId);
        assertThat(response.reservationId()).isEqualTo(reservationId);
        assertThat(response.state()).isEqualTo(LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED);
        assertThat(response.closedAt()).isNotNull();
        assertThat(response.closedAtAsLocalDateTime()).isEqualTo("2026-11-06T12:00:00");
        assertThat(requestMethod.get()).isEqualTo("POST");
        assertThat(requestedUri.get()).isEqualTo(BASE_PATH + "/orders/" + orderId + "/closure");
        assertThat(requestBody.get()).contains("\"hold_id\":\"hold-closure-123\"",
                "\"reason\":\"DELIVERY_BLOCKED_TIMEOUT\"",
                "\"contract_version\":\"b8-candidate-1\"");
    }

    @Test
    @DisplayName("closeOrder on 409 order_already_delivered throws non-retryable LlmCreditMarketException")
    void closeOrder_alreadyDelivered_throwsNonRetryableException() {
        UUID orderId = UUID.randomUUID();
        respond(409, """
                {
                    "code": "%s",
                    "status": 409,
                    "retryable": false,
                    "title": "Order Already Delivered",
                    "detail": "Order has already been delivered and cannot be closed"
                }
                """.formatted(LlmOrderClosureConstants.CODE_ORDER_ALREADY_DELIVERED));

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);

        assertThatThrownBy(() -> buildClient().closeOrder(TestOrganizations.ORG_A, orderId, request))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo(LlmOrderClosureConstants.CODE_ORDER_ALREADY_DELIVERED);
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.isRetryable()).isFalse();
                });
    }

    @Test
    @DisplayName("closeOrder on 5xx or unavailable throws retryable LlmCreditMarketException")
    void closeOrder_5xx_throwsRetryableException() {
        UUID orderId = UUID.randomUUID();
        respond(503, """
                {
                    "code": "credit_market_unavailable",
                    "status": 503,
                    "retryable": true,
                    "title": "Service Unavailable",
                    "detail": "LLM service temporarily overloaded"
                }
                """);

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);

        assertThatThrownBy(() -> buildClient().closeOrder(TestOrganizations.ORG_A, orderId, request))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.isRetryable()).isTrue();
                    assertThat(e.getHttpStatus()).isEqualTo(503);
                });
    }

    @Test
    @DisplayName("closeOrder is idempotent on repeat")
    void closeOrder_idempotentRepeat() {
        UUID orderId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        String json = """
                {
                    "order_id": "%s",
                    "reservation_id": "%s",
                    "state": "CLOSED_UNDELIVERED",
                    "closed_at": "2026-11-06T12:00:00Z"
                }
                """.formatted(orderId, reservationId);
        respond(200, json);
        respond(200, json);

        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                "hold-1", LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT);

        LlmOrderClosureResponseDto first = buildClient().closeOrder(TestOrganizations.ORG_A, orderId, request);
        LlmOrderClosureResponseDto second = buildClient().closeOrder(TestOrganizations.ORG_A, orderId, request);

        assertThat(first).isEqualTo(second);
        assertThat(first.state()).isEqualTo("CLOSED_UNDELIVERED");
    }

    @ParameterizedTest(name = "{0} -> status {1}, retryable {2}, unknown {3}")
    @CsvSource({
            "invalid_request, 400, false, false",
            "caller_not_authorized, 403, false, false",
            "context_mismatch, 403, false, false",
            "context_not_found, 404, false, false",
            "capacity_pool_not_found, 404, false, false",
            "capacity_pool_closed, 409, false, false",
            "idempotency_conflict, 409, false, false",
            "order_state_conflict, 409, false, false",
            "already_delivered, 409, false, false",
            "payment_committed, 409, false, false",
            "delivery_blocked, 409, true, false",
            "payment_held, 422, true, false",
            "payment_released, 422, false, false",
            "payment_evidence_mismatch, 422, false, false",
            "payment_unverifiable, 503, true, true",
            "credit_market_unavailable, 503, true, true",
            "credit_market_internal_error, 500, false, true"
    })
    @DisplayName("Error codes from contract §8 are correctly mapped with retryable and outcomeUnknown flags")
    void contractErrorCodes_mappedCorrectly(String code, int status, boolean retryable, boolean outcomeUnknown) {
        respond(status, """
                {
                    "code": "%s",
                    "retryable": %s,
                    "request_id": "req-12345"
                }
                """.formatted(code, retryable));

        assertThatThrownBy(() -> buildClient().getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID()))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.getCode()).isEqualTo(code);
                    assertThat(e.getHttpStatus()).isEqualTo(status);
                    assertThat(e.isRetryable()).isEqualTo(retryable);
                    assertThat(e.isOutcomeUnknown()).isEqualTo(outcomeUnknown);
                    assertThat(e.getRequestId()).isEqualTo("req-12345");
                });
    }

    @Test
    @DisplayName("Incoming traceparent is propagated; if absent, a new valid W3C traceparent is generated")
    void traceparent_propagationAndGeneration() {
        respond(200, "{\"state\":\"OPEN\",\"capacity_pool_id\":\"" + UUID.randomUUID() + "\"}");

        // 1. Without incoming traceparent: generates valid W3C traceparent
        buildClient().getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID());
        String generated = traceparents.get(traceparents.size() - 1);
        assertValidW3cTraceparent(generated);

        // 2. With incoming traceparent: propagates existing
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        String incoming = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        mockRequest.addHeader("traceparent", incoming);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(mockRequest));

        respond(200, "{\"state\":\"OPEN\",\"capacity_pool_id\":\"" + UUID.randomUUID() + "\"}");
        buildClient().getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID());
        String forwarded = traceparents.get(traceparents.size() - 1);
        assertThat(forwarded).isEqualTo(incoming);
    }

    @Test
    @DisplayName("X-Request-Id is generated as a fresh UUID on every outgoing call")
    void requestId_freshOnEveryCall() {
        respond(200, "{\"state\":\"OPEN\",\"capacity_pool_id\":\"" + UUID.randomUUID() + "\"}");
        respond(200, "{\"state\":\"OPEN\",\"capacity_pool_id\":\"" + UUID.randomUUID() + "\"}");

        HttpLlmCreditMarketClient client = buildClient();
        client.getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID());
        client.getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID());

        assertThat(requestIds).hasSize(2);
        assertThat(requestIds.get(0)).isNotBlank();
        assertThat(requestIds.get(1)).isNotBlank();
        assertThat(requestIds.get(0)).isNotEqualTo(requestIds.get(1));
        assertThat(UUID.fromString(requestIds.get(0))).isNotNull();
        assertThat(UUID.fromString(requestIds.get(1))).isNotNull();
    }

    @Test
    @DisplayName("Timeout causes outcomeUnknown=true and retryable=true")
    void timeout_causesOutcomeUnknown() {
        HttpLlmCreditMarketClient client = buildClient(10, 10);
        // Server will sleep and not reply within 10ms
        replies.add(new Reply(200, "slow") {
            @Override
            String body() {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return super.body();
            }
        });

        assertThatThrownBy(() -> client.getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID()))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.isOutcomeUnknown()).isTrue();
                    assertThat(e.isRetryable()).isTrue();
                });
    }

    @Test
    @DisplayName("IOException (unreachable port) causes outcomeUnknown=true and retryable=true")
    void ioException_causesOutcomeUnknown() throws IOException {
        int closedPort;
        try (ServerSocket s = new ServerSocket(0)) {
            closedPort = s.getLocalPort();
        }

        RestClient gatewayRestClient = RestClient.builder().baseUrl("http://localhost:" + closedPort).build();
        ServiceTokenBearerInterceptor tokenInterceptor =
                new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
        HttpLlmCreditMarketClient client = new HttpLlmCreditMarketClient(
                gatewayRestClient,
                tokenInterceptor,
                BASE_PATH,
                1000,
                1000,
                "http://localhost:" + closedPort,
                new ObjectMapper()
        );

        assertThatThrownBy(() -> client.getPool(TestOrganizations.ORG_A, COHORT_ID, UUID.randomUUID()))
                .isInstanceOf(LlmCreditMarketException.class)
                .satisfies(ex -> {
                    LlmCreditMarketException e = (LlmCreditMarketException) ex;
                    assertThat(e.isOutcomeUnknown()).isTrue();
                    assertThat(e.isRetryable()).isTrue();
                });
    }

    @Test
    @DisplayName("Null parameters are validated before HTTP call")
    void nullArguments_validated() {
        HttpLlmCreditMarketClient client = buildClient();

        assertThatThrownBy(() -> client.linkPool(null, COHORT_ID, OFFER_REF, CREDITS_QTY))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.getPool(TestOrganizations.ORG_A, null, UUID.randomUUID()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.reserve(null, mock(LlmReserveRequestDto.class)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.getOrder(TestOrganizations.ORG_A, COHORT_ID, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.deliver(TestOrganizations.ORG_A, COHORT_ID, null, UUID.randomUUID(), "hld"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.cancel(null, COHORT_ID, UUID.randomUUID(), UUID.randomUUID(), "hld"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.requestClosure(TestOrganizations.ORG_A, COHORT_ID, null))
                .isInstanceOf(NullPointerException.class);
    }

    private static void assertValidW3cTraceparent(String traceparent) {
        assertThat(traceparent).isNotNull().matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");
    }

    private static class Reply {
        private final int status;
        private final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }

        int status() {
            return status;
        }

        String body() {
            return body;
        }
    }
}

package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.configs.AccountingClientProperties;
import ar.edu.utn.frc.tup.p4.configs.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireResponse;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * REST HTTP adapter implementing {@link OrderHoldSyncClient} to create and
 * confirm coin holds synchronously in Accounting.
 * Active bean only when {@code market.holds.orders.transport=http} and
 * {@code market.accounting.client=gateway}.
 *
 * <p>Uses the shared {@code gatewayRestClient} with timeouts from
 * {@link AccountingClientProperties} and attaches the Accounting write
 * service token interceptor with scope {@code accounting.hold.write}.
 * Handles business rejections without throwing and performs a single
 * retry with the same request ID when an attempt yields an UNKNOWN outcome.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class HttpOrderHoldSyncClient implements OrderHoldSyncClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpOrderHoldSyncClient.class);

    /**
     * Relative path pattern for creating a coin hold.
     */
    static final String CREATE_HOLD_PATH = "/api/accounting/courses/{courseId}/coin-holds";

    /**
     * Relative path pattern for confirming an existing coin hold.
     */
    static final String CONFIRM_HOLD_PATH = "/api/accounting/holds/{holdId}/confirm";

    /**
     * Principal type header value for inter-service calls.
     */
    private static final String SERVICE_PRINCIPAL = "service";

    /**
     * Reader of Accounting's error bodies.
     */
    private static final ObjectMapper ERROR_READER = new ObjectMapper();

    /**
     * HTTP REST client configured with trace propagation, timeouts, and write token interceptor.
     */
    private final RestClient restClient;

    /**
     * Constructs the HTTP client pointed at the API Gateway or base URL override.
     *
     * @param gatewayRestClient shared gateway {@link RestClient}
     * @param properties configuration properties with connection and read timeouts
     * @param accountingUrlOverride optional base URL override
     * @param tokenInterceptor interceptor sending the Accounting write token
     */
    @Autowired
    public HttpOrderHoldSyncClient(
            @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
            AccountingClientProperties properties,
            @Value("${app.accounting.url:}") String accountingUrlOverride,
            @Qualifier(ServiceTokenConfig.ACCOUNTING_WRITE_TOKEN_INTERCEPTOR)
            ClientHttpRequestInterceptor tokenInterceptor) {
        Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(tokenInterceptor, "tokenInterceptor must not be null");

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

        RestClient.Builder builder = gatewayRestClient.mutate()
                .requestFactory(requestFactory)
                .requestInterceptor(tokenInterceptor);
        if (accountingUrlOverride != null && !accountingUrlOverride.isBlank()) {
            builder.baseUrl(accountingUrlOverride);
        }
        this.restClient = builder.build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public OrderHoldResult createHold(OrderHoldCreateRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return executeWithRetry(() -> executeCreateHoldAttempt(request));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public OrderHoldResult confirmHold(OrderHoldConfirmRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return executeWithRetry(() -> executeConfirmHoldAttempt(request));
    }

    /**
     * Executes an operation attempt and retries once if the initial outcome is UNKNOWN.
     *
     * @param attempt supplier of the operation attempt outcome
     * @return final {@link OrderHoldResult}
     */
    private OrderHoldResult executeWithRetry(Supplier<OrderHoldResult> attempt) {
        OrderHoldResult result = attempt.get();
        if (result instanceof OrderHoldResult.Unknown) {
            LOGGER.warn("Order hold operation resulted in UNKNOWN; performing single retry with same request_id");
            result = attempt.get();
        }
        return result;
    }

    /**
     * Executes a single attempt to create a coin hold.
     *
     * @param request creation request
     * @return attempt result
     */
    private OrderHoldResult executeCreateHoldAttempt(OrderHoldCreateRequest request) {
        OrderHoldWireCreateRequest wireRequest = new OrderHoldWireCreateRequest(
                request.requestId(),
                request.studentId(),
                request.orderId(),
                request.orderType(),
                request.amount(),
                request.offerId(),
                request.creditsQuantity());

        try {
            OrderHoldWireResponse response = CourseCallOrganization.runAs(request.organizationId(), () ->
                    restClient.post()
                            .uri(CREATE_HOLD_PATH, request.courseId())
                            .header("X-Organization-Id", request.organizationId().toString())
                            .header("X-Principal-Type", SERVICE_PRINCIPAL)
                            .contentType(MediaType.APPLICATION_JSON)
                            .accept(MediaType.APPLICATION_JSON)
                            .body(wireRequest)
                            .retrieve()
                            .body(OrderHoldWireResponse.class));

            if (response == null || response.holdId() == null) {
                return new OrderHoldResult.Unknown("Empty response from Accounting for order " + request.orderId());
            }
            return new OrderHoldResult.Granted(response.holdId(), response.expiresAt(), response.amount());
        } catch (HttpClientErrorException ex) {
            return handleClientError(ex);
        } catch (HttpServerErrorException ex) {
            return new OrderHoldResult.Unknown("Accounting server error: " + ex.getStatusCode(), ex);
        } catch (ResourceAccessException ex) {
            return new OrderHoldResult.Unknown("Accounting timeout or connection error: " + ex.getMessage(), ex);
        } catch (ServiceTokenUnavailableException ex) {
            return new OrderHoldResult.Unknown("Accounting service token unavailable: " + ex.getMessage(), ex);
        } catch (RestClientException ex) {
            return new OrderHoldResult.Unknown("Accounting REST client failure: " + ex.getMessage(), ex);
        }
    }

    /**
     * Executes a single attempt to confirm an existing coin hold.
     *
     * @param request confirmation request
     * @return attempt result
     */
    private OrderHoldResult executeConfirmHoldAttempt(OrderHoldConfirmRequest request) {
        OrderHoldWireConfirmRequest wireRequest = new OrderHoldWireConfirmRequest(
                request.requestId(),
                request.settlement());

        try {
            OrderHoldWireResponse response = CourseCallOrganization.runAs(request.organizationId(), () ->
                    restClient.post()
                            .uri(CONFIRM_HOLD_PATH, request.holdId())
                            .header("X-Organization-Id", request.organizationId().toString())
                            .header("X-Principal-Type", SERVICE_PRINCIPAL)
                            .contentType(MediaType.APPLICATION_JSON)
                            .accept(MediaType.APPLICATION_JSON)
                            .body(wireRequest)
                            .retrieve()
                            .body(OrderHoldWireResponse.class));

            if (response == null || response.holdId() == null) {
                return new OrderHoldResult.Unknown("Empty response from Accounting for hold " + request.holdId());
            }
            return new OrderHoldResult.Confirmed(response.holdId(), response.expiresAt(), response.amount());
        } catch (HttpClientErrorException ex) {
            return handleClientError(ex);
        } catch (HttpServerErrorException ex) {
            return new OrderHoldResult.Unknown("Accounting server error: " + ex.getStatusCode(), ex);
        } catch (ResourceAccessException ex) {
            return new OrderHoldResult.Unknown("Accounting timeout or connection error: " + ex.getMessage(), ex);
        } catch (ServiceTokenUnavailableException ex) {
            return new OrderHoldResult.Unknown("Accounting service token unavailable: " + ex.getMessage(), ex);
        } catch (RestClientException ex) {
            return new OrderHoldResult.Unknown("Accounting REST client failure: " + ex.getMessage(), ex);
        }
    }

    /**
     * Distinguishes contract business rejections (400, 404, 409, 422) from auth/gateway failures (401, 403).
     *
     * @param ex HTTP 4xx exception
     * @return {@link OrderHoldResult.Rejected} for business errors, or {@link OrderHoldResult.Unknown} for auth issues
     */
    private static OrderHoldResult handleClientError(HttpClientErrorException ex) {
        HttpStatusCode status = ex.getStatusCode();
        if (status.equals(HttpStatus.UNAUTHORIZED) || status.equals(HttpStatus.FORBIDDEN)) {
            return new OrderHoldResult.Unknown("Accounting auth failure (check token and permissions): "
                    + status, ex);
        }
        String body = ex.getResponseBodyAsString();
        try {
            ErrorApiDto errorDto = ERROR_READER.readValue(body, ErrorApiDto.class);
            if (errorDto != null) {
                return new OrderHoldResult.Rejected(errorDto.resolveReason(), errorDto.resolveMessage());
            }
        } catch (IOException ignored) {
            LOGGER.debug("Could not parse ErrorApi body: {}", body);
        }
        return new OrderHoldResult.Rejected("HTTP_" + status.value(), body != null ? body : ex.getStatusText());
    }

    /**
     * Internal representation of Accounting's {@code ErrorApi}.
     *
     * @param error machine readable error string
     * @param code error code string
     * @param message human readable error message
     * @param detail additional detail message
     * @param status HTTP status code reported in body
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ErrorApiDto(
            String error,
            String code,
            String message,
            String detail,
            Integer status
    ) {
        String resolveReason() {
            if (error != null && !error.isBlank()) {
                return error;
            }
            if (code != null && !code.isBlank()) {
                return code;
            }
            return "UNKNOWN_REJECTION";
        }

        String resolveMessage() {
            if (message != null && !message.isBlank()) {
                return message;
            }
            if (detail != null && !detail.isBlank()) {
                return detail;
            }
            return "";
        }
    }
}

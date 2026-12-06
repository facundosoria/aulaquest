package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.configs.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.LlmServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmCancelRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmDeliveryRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmLinkPoolRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmProblemDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * REST HTTP client for communicating with external LLM Credit Market
 * (contract {@code b8-candidate-1}).
 * Active when {@code market.ai-credits.client=gateway}.
 */
@Component
@ConditionalOnProperty(name = "market.ai-credits.client", havingValue = "gateway")
@SuppressWarnings("PMD.GodClass")
public class HttpLlmCreditMarketClient implements LlmCreditMarketClient {

    /** HTTP 400 Bad Request. */
    private static final int HTTP_BAD_REQUEST = 400;

    /** HTTP 403 Forbidden. */
    private static final int HTTP_FORBIDDEN = 403;

    /** HTTP 404 Not Found. */
    private static final int HTTP_NOT_FOUND = 404;

    /** HTTP 409 Conflict. */
    private static final int HTTP_CONFLICT = 409;

    /** HTTP 422 Unprocessable Entity. */
    private static final int HTTP_UNPROCESSABLE_ENTITY = 422;

    /** HTTP 500 Internal Server Error. */
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;

    /** HTTP 503 Service Unavailable. */
    private static final int HTTP_SERVICE_UNAVAILABLE = 503;

    /** Hex length of a W3C traceparent span id segment. */
    private static final int SPAN_ID_HEX_LENGTH = 16;

    /** Validation message for organizationId. */
    private static final String ORG_ID_NOT_NULL = "organizationId must not be null";

    /** Validation message for cohortId. */
    private static final String COHORT_ID_NOT_NULL = "cohortId must not be null";

    /** Validation message for llmOrderId. */
    private static final String LLM_ORDER_ID_NOT_NULL = "llmOrderId must not be null";

    /** Validation message for capacityPoolId. */
    private static final String POOL_ID_NOT_NULL = "capacityPoolId must not be null";

    /** Validation message for reservationId. */
    private static final String RESERVATION_ID_NOT_NULL = "reservationId must not be null";

    /**
     * HTTP REST client configured with trace headers and tokens.
     */
    private final RestClient restClient;

    /**
     * Base path prefix for credit market endpoints.
     */
    private final String basePath;

    /**
     * JSON mapper for error problem detail parsing.
     */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the HTTP client pointed at API Gateway or direct override.
     *
     * @param gatewayRestClient base gateway rest client builder
     * @param tokenInterceptor service token interceptor for LLM destination
     * @param basePathPrefix base URI prefix
     * @param connectTimeoutMs connect timeout in milliseconds
     * @param readTimeoutMs read timeout in milliseconds
     * @param urlOverride optional base URL override
     * @param mapper jackson object mapper
     */
    @Autowired
    public HttpLlmCreditMarketClient(
            @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
            @Qualifier(LlmServiceTokenConfig.LLM_TOKEN_INTERCEPTOR) ClientHttpRequestInterceptor tokenInterceptor,
            @Value("${market.ai-credits.base-path:/api/llm/internal/v1/credit-market}") String basePathPrefix,
            @Value("${market.ai-credits.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${market.ai-credits.read-timeout-ms:3000}") long readTimeoutMs,
            @Value("${market.ai-credits.url:}") String urlOverride,
            @Autowired(required = false) ObjectMapper mapper) {
        Objects.requireNonNull(gatewayRestClient, "gatewayRestClient must not be null");
        Objects.requireNonNull(tokenInterceptor, "tokenInterceptor must not be null");

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        ClientHttpRequestInterceptor headerInterceptor = (request, body, execution) -> {
            request.getHeaders().set(IdentityHeaders.REQUEST_ID, UUID.randomUUID().toString());
            ensureTraceparent(request.getHeaders());
            return execution.execute(request, body);
        };

        RestClient.Builder builder = gatewayRestClient.mutate()
                .requestFactory(requestFactory)
                .requestInterceptor(headerInterceptor)
                .requestInterceptor(tokenInterceptor);
        if (urlOverride != null && !urlOverride.isBlank()) {
            builder.baseUrl(urlOverride);
        }
        this.restClient = builder.build();
        this.basePath = basePathPrefix != null && !basePathPrefix.isBlank()
                ? basePathPrefix : "/api/llm/internal/v1/credit-market";
        this.objectMapper = mapper != null ? mapper : new ObjectMapper();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmPoolDto linkPool(UUID organizationId, String cohortId, String offerRef, int creditsQuantity) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(offerRef, "offerRef must not be null");

        LlmLinkPoolRequestDto body = new LlmLinkPoolRequestDto(organizationId, cohortId, offerRef, creditsQuantity);
        return CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.post()
                .uri(basePath + "/pools/link")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(LlmPoolDto.class), false));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmPoolDto getPool(UUID organizationId, String cohortId, UUID capacityPoolId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(capacityPoolId, POOL_ID_NOT_NULL);

        return CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.get()
                .uri(basePath + "/pools/{capacityPoolId}?cohort_id={cohortId}", capacityPoolId, cohortId)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(LlmPoolDto.class), false));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderDto reserve(UUID llmOrderId, LlmReserveRequestDto request) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(request.organizationId(), ORG_ID_NOT_NULL);

        return CourseCallOrganization.runAs(request.organizationId(), () -> execute(() -> restClient.put()
                .uri(basePath + "/orders/{llmOrderId}/reservation", llmOrderId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(LlmOrderDto.class), false));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<LlmOrderDto> getOrder(UUID organizationId, String cohortId, UUID llmOrderId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);

        LlmOrderDto order = CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.get()
                .uri(basePath + "/orders/{llmOrderId}?cohort_id={cohortId}", llmOrderId, cohortId)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(LlmOrderDto.class), true));

        return Optional.ofNullable(order);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderDto deliver(UUID organizationId, String cohortId, UUID llmOrderId, UUID reservationId,
                               String holdId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(reservationId, RESERVATION_ID_NOT_NULL);
        Objects.requireNonNull(holdId, "holdId must not be null");

        LlmDeliveryRequestDto body = new LlmDeliveryRequestDto(organizationId, cohortId, reservationId, holdId);
        return CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.post()
                .uri(basePath + "/orders/{llmOrderId}/delivery", llmOrderId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(LlmOrderDto.class), false));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderDto cancel(UUID organizationId, String cohortId, UUID llmOrderId, UUID reservationId,
                              String holdId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(reservationId, RESERVATION_ID_NOT_NULL);

        LlmCancelRequestDto body = new LlmCancelRequestDto(organizationId, cohortId, reservationId, holdId);
        return CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.post()
                .uri(basePath + "/orders/{llmOrderId}/cancellation", llmOrderId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(LlmOrderDto.class), false));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmPoolDto requestClosure(UUID organizationId, String cohortId, UUID capacityPoolId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(capacityPoolId, POOL_ID_NOT_NULL);

        LlmClosureRequestDto body = new LlmClosureRequestDto(organizationId, cohortId);
        return CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.post()
                .uri(basePath + "/pools/{capacityPoolId}/closure-requests", capacityPoolId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(LlmPoolDto.class), false));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderClosureResponseDto closeOrder(UUID organizationId, UUID llmOrderId,
                                                 LlmOrderClosureRequestDto request) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(request, "request must not be null");

        return CourseCallOrganization.runAs(organizationId, () -> execute(() -> restClient.post()
                .uri(basePath + "/orders/{llmOrderId}/closure", llmOrderId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(LlmOrderClosureResponseDto.class), false));
    }

    /**
     * Executes an HTTP operation, translating
     * exceptions into {@link LlmCreditMarketException}.
     *
     * @param call HTTP execution supplier
     * @param isGetOrder whether the operation is {@link #getOrder}
     * @param <T> result type
     * @return call result, or {@code null} if 404 order_not_found on getOrder
     */
    private <T> T execute(Supplier<T> call, boolean isGetOrder) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            return handleResponseException(ex, isGetOrder);
        } catch (ResourceAccessException ex) {
            boolean isTimeout = isTimeoutException(ex);
            String code = isTimeout ? "timeout" : "io_error";
            throw new LlmCreditMarketException(
                    "LLM credit market communication failed: " + ex.getMessage(),
                    code,
                    null,
                    true,
                    true,
                    null,
                    ex
            );
        } catch (RestClientException ex) {
            throw new LlmCreditMarketException(
                    "LLM credit market client error: " + ex.getMessage(),
                    "client_error",
                    null,
                    true,
                    true,
                    null,
                    ex
            );
        }
    }

    private <T> T handleResponseException(RestClientResponseException ex, boolean isGetOrder) {
        int status = ex.getStatusCode().value();
        LlmProblemDetailDto problem = parseProblem(ex);
        String code = problem != null && problem.code() != null ? problem.code() : defaultCodeFor(status);
        String requestId = problem != null ? problem.requestId() : null;

        if (isGetOrder && status == HTTP_NOT_FOUND
                && ("order_not_found".equals(code) || "not_found".equals(code))) {
            return null;
        }

        boolean retryable = resolveRetryable(problem, code, status);
        boolean outcomeUnknown = status >= HTTP_INTERNAL_SERVER_ERROR
                || "credit_market_unavailable".equals(code)
                || "credit_market_internal_error".equals(code);

        throw new LlmCreditMarketException(
                "LLM credit market returned status " + status + " (" + code + ")",
                code,
                status,
                retryable,
                outcomeUnknown,
                requestId,
                ex
        );
    }

    @SuppressWarnings("PMD.EmptyCatchBlock")
    private LlmProblemDetailDto parseProblem(RestClientResponseException ex) {
        try {
            LlmProblemDetailDto dto = ex.getResponseBodyAs(LlmProblemDetailDto.class);
            if (dto != null) {
                return dto;
            }
        } catch (Exception ignore) {
            // fallback to objectMapper
        }
        if (objectMapper != null) {
            try {
                String body = ex.getResponseBodyAsString();
                if (body != null && !body.isBlank()) {
                    return objectMapper.readValue(body, LlmProblemDetailDto.class);
                }
            } catch (Exception ignore) {
                // unable to parse
            }
        }
        return null;
    }

    private static boolean resolveRetryable(LlmProblemDetailDto problem, String code, int status) {
        if (problem != null && problem.retryable() != null) {
            return problem.retryable();
        }
        return switch (code) {
            case "delivery_blocked", "payment_held", "payment_unverifiable", "credit_market_unavailable" -> true;
            default -> status == HTTP_SERVICE_UNAVAILABLE;
        };
    }

    private static String defaultCodeFor(int status) {
        return switch (status) {
            case HTTP_BAD_REQUEST -> "invalid_request";
            case HTTP_FORBIDDEN -> "caller_not_authorized";
            case HTTP_NOT_FOUND -> "order_not_found";
            case HTTP_CONFLICT -> "order_state_conflict";
            case HTTP_UNPROCESSABLE_ENTITY -> "payment_evidence_mismatch";
            case HTTP_INTERNAL_SERVER_ERROR -> "credit_market_internal_error";
            case HTTP_SERVICE_UNAVAILABLE -> "credit_market_unavailable";
            default -> "http_" + status;
        };
    }

    private static boolean isTimeoutException(ResourceAccessException ex) {
        Throwable cause = ex.getCause();
        while (cause != null) {
            if (cause instanceof java.net.SocketTimeoutException
                    || cause instanceof java.util.concurrent.TimeoutException
                    || (cause instanceof IOException && cause.getClass().getSimpleName().contains("Timeout"))) {
                return true;
            }
            if (cause.getMessage() != null && cause.getMessage().toLowerCase(Locale.ROOT).contains("timed out")) {
                return true;
            }
            cause = cause.getCause();
        }
        return ex.getMessage() != null && ex.getMessage().toLowerCase(Locale.ROOT).contains("timed out");
    }

    private void ensureTraceparent(HttpHeaders headers) {
        String incoming = resolveIncomingTraceparent();
        if (incoming != null && !incoming.isBlank()) {
            headers.set("traceparent", incoming);
        } else {
            headers.set("traceparent", generateW3cTraceparent());
        }
    }

    private String resolveIncomingTraceparent() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            String tp = sra.getRequest().getHeader("traceparent");
            if (tp != null && !tp.isBlank()) {
                return tp;
            }
        }
        return null;
    }

    static String generateW3cTraceparent() {
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, SPAN_ID_HEX_LENGTH);
        return "00-" + traceId + "-" + spanId + "-01";
    }
}

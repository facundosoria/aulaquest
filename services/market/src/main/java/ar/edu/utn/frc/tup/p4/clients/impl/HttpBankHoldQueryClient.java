package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.configs.AccountingClientProperties;
import ar.edu.utn.frc.tup.p4.configs.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * REST HTTP client for querying a coin hold's current status from Accounting
 * ({@code GET /api/accounting/holds/{holdId}}).
 * Registered only under the {@code kafka} transport.
 * Derives its own copy of the {@code gatewayRestClient} bean for trace
 * propagation, configures connection and read timeouts from
 * {@link AccountingClientProperties} and appends the Accounting token
 * interceptor last: every query carries Mercado's own service token for
 * {@code accounting-service} with the scope {@code accounting.account.read}
 * (US-5193 T09), renewed by the provider and retried once on a {@code 401}.
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class HttpBankHoldQueryClient implements BankHoldQueryClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpBankHoldQueryClient.class);

    /**
     * Relative path pattern to query coin holds.
     */
    static final String HOLDS_PATH = "/api/accounting/holds/{holdId}";

    /**
     * Relative path pattern to query coin holds by order.
     */
    static final String HOLDS_BY_ORDER_PATH =
            "/api/accounting/holds?course_id={courseId}&student_id={studentId}&order_id={orderId}";

    /**
     * HTTP REST client configured with trace propagation, timeouts and the
     * Accounting token interceptor.
     */
    private final RestClient restClient;

    /**
     * Constructs the HTTP client pointed at the API Gateway or direct override.
     * The token is always requested through the Gateway by the provider, even
     * with the override.
     *
     * @param gatewayRestClient shared gateway {@link RestClient}, left untouched
     * @param properties configuration properties for Accounting client
     * @param accountingUrlOverride optional base URL override
     * @param tokenInterceptor interceptor that sends the Accounting service token
     */
    @Autowired
    public HttpBankHoldQueryClient(
            @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
            AccountingClientProperties properties,
            @Value("${app.accounting.url:}") String accountingUrlOverride,
            @Qualifier(ServiceTokenConfig.ACCOUNTING_TOKEN_INTERCEPTOR) ClientHttpRequestInterceptor tokenInterceptor) {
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
    public BankHoldStatusResponseDto getHoldStatus(String holdId, UUID organizationId) {
        if (holdId == null || holdId.isBlank()) {
            throw new IllegalArgumentException("holdId must not be null or blank");
        }
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        try {
            // The query only repeats the organization the token carries, so Accounting can compare them.
            AccountingHoldWireDto wire = CourseCallOrganization.runAs(organizationId, () -> restClient.get()
                    .uri(HOLDS_PATH + "?organization_id={organizationId}", holdId, organizationId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(AccountingHoldWireDto.class));

            if (wire == null) {
                throw new BankHoldUnavailableException("Empty response from Accounting for holdId=" + holdId);
            }
            BankHoldStatus status = BankHoldStatus.fromWireCode(wire.status());
            if (status == BankHoldStatus.UNKNOWN) {
                LOGGER.warn("Unknown wire status received for holdId={}: {}", holdId, wire.status());
            }
            return new BankHoldStatusResponseDto(
                    wire.holdId() != null ? wire.holdId().toString() : holdId,
                    wire.orderId(),
                    wire.orderType(),
                    wire.amount(),
                    status,
                    wire.expiresAt(),
                    wire.releaseReason());
        } catch (HttpClientErrorException.NotFound ex) {
            throw new BankHoldNotFoundException("Hold not found in Accounting: " + holdId, ex);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            throw new BankHoldUnavailableException("Accounting rejected the hold query (check APP_CLIENT_SECRET and "
                    + "that the scope of market.service-token.accounting-scope is a need of market-service), holdId="
                    + holdId, ex);
        } catch (ServiceTokenUnavailableException ex) {
            throw new BankHoldUnavailableException(
                    "No service token for the Accounting hold query, holdId=" + holdId, ex);
        } catch (RestClientException ex) {
            throw new BankHoldUnavailableException("Accounting hold query unavailable for holdId=" + holdId, ex);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public BankHoldStatusResponseDto getHoldByOrder(String courseId, String studentId, String orderId, UUID organizationId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("courseId must not be null or blank");
        }
        if (studentId == null || studentId.isBlank()) {
            throw new IllegalArgumentException("studentId must not be null or blank");
        }
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("orderId must not be null or blank");
        }
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        try {
            AccountingHoldWireDto wire = CourseCallOrganization.runAs(organizationId, () -> restClient.get()
                    .uri(HOLDS_BY_ORDER_PATH, courseId, studentId, orderId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(AccountingHoldWireDto.class));

            if (wire == null) {
                throw new BankHoldUnavailableException("Empty response from Accounting for orderId=" + orderId);
            }
            BankHoldStatus status = BankHoldStatus.fromWireCode(wire.status());
            if (status == BankHoldStatus.UNKNOWN) {
                LOGGER.warn("Unknown wire status received for orderId={}: {}", orderId, wire.status());
            }
            return new BankHoldStatusResponseDto(
                    wire.holdId() != null ? wire.holdId().toString() : null,
                    wire.orderId() != null ? wire.orderId() : orderId,
                    wire.orderType(),
                    wire.amount(),
                    status,
                    wire.expiresAt(),
                    wire.releaseReason());
        } catch (HttpClientErrorException.NotFound ex) {
            throw new BankHoldNotFoundException("Hold not found in Accounting for order: " + orderId, ex);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            throw new BankHoldUnavailableException("Accounting rejected the hold query (check APP_CLIENT_SECRET and "
                    + "that the scope of market.service-token.accounting-scope is a need of market-service), orderId="
                    + orderId, ex);
        } catch (ServiceTokenUnavailableException ex) {
            throw new BankHoldUnavailableException(
                    "No service token for the Accounting hold query, orderId=" + orderId, ex);
        } catch (RestClientException ex) {
            throw new BankHoldUnavailableException("Accounting hold query unavailable for orderId=" + orderId, ex);
        }
    }

    /**
     * Internal wire mapping of Accounting's {@code CoinHoldStatusResponse}.
     * Reads the snake_case names; camelCase is accepted via {@link JsonAlias}.
     *
     * @param holdId hold UUID
     * @param orderId order reference
     * @param orderType order type wire string
     * @param amount held coin amount
     * @param status hold status wire string
     * @param expiresAt hold expiration instant
     * @param releaseReason release reason wire string
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record AccountingHoldWireDto(
            @JsonProperty("hold_id") @JsonAlias("holdId") UUID holdId,
            @JsonProperty("order_id") @JsonAlias("orderId") String orderId,
            @JsonProperty("order_type") @JsonAlias("orderType") String orderType,
            BigDecimal amount,
            String status,
            @JsonProperty("expires_at") @JsonAlias("expiresAt") Instant expiresAt,
            @JsonProperty("release_reason") @JsonAlias("releaseReason") String releaseReason) {
    }
}

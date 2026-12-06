package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.configs.AccountingClientProperties;
import ar.edu.utn.frc.tup.p4.configs.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Optional;

/**
 * Real {@link AccountingEquipSummaryClient} (US-6268 T01): calls Accounting
 * through the API Gateway, never directly. Registered only with
 * {@code market.accounting.client=gateway}. Derives its own copy of the
 * {@code gatewayRestClient} bean, so trace headers keep propagating, bounds it
 * with the configured connect and read timeouts and appends the Accounting
 * token interceptor last: every call carries Mercado's own service token for
 * {@code accounting-service} with the scope {@code accounting.account.read}
 * (US-5193 T09), renewed by the provider and retried once on a {@code 401}.
 *
 * <p>Fails closed: only a 404 whose body says {@code ACCOUNT_NOT_FOUND} means
 * "no account". Any other 404 (a missing route, for example Accounting with
 * {@code app.inventory.queries.enabled=false} or a Gateway without the route),
 * a 200 without {@code currentLives}, a service token that cannot be obtained,
 * or any other error is reported as unavailable, so the life cap is never
 * skipped by mistake.</p>
 */
@Component
@ConditionalOnProperty(name = "market.accounting.client", havingValue = "gateway")
public class GatewayAccountingEquipSummaryClient implements AccountingEquipSummaryClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayAccountingEquipSummaryClient.class);

    /**
     * Gateway route of Accounting's equip summary.
     */
    static final String EQUIP_SUMMARY_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/equip-summary";

    /**
     * Accounting's {@code error} code for a student without an account.
     */
    static final String ACCOUNT_NOT_FOUND = "ACCOUNT_NOT_FOUND";

    /**
     * Reader of Accounting's error bodies.
     */
    private static final ObjectMapper ERROR_READER = new ObjectMapper();

    /**
     * Gateway client bounded by the Accounting timeouts, with the Accounting
     * token interceptor last.
     */
    private final RestClient restClient;

    /**
     * Builds the client on top of the shared gateway client.
     *
     * @param gatewayRestClient client pointed at the API Gateway, left untouched
     * @param properties Accounting client configuration (timeouts)
     * @param tokenInterceptor interceptor that sends the Accounting service token
     */
    public GatewayAccountingEquipSummaryClient(
            @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
            AccountingClientProperties properties,
            @Qualifier(ServiceTokenConfig.ACCOUNTING_TOKEN_INTERCEPTOR) ClientHttpRequestInterceptor tokenInterceptor) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = gatewayRestClient.mutate()
                .requestFactory(requestFactory)
                .requestInterceptor(tokenInterceptor)
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<AccountingEquipSummaryDto> getEquipSummary(String courseId, String studentId) {
        try {
            AccountingEquipSummaryDto summary = restClient.get()
                    .uri(EQUIP_SUMMARY_PATH, courseId, studentId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(AccountingEquipSummaryDto.class);
            if (summary == null || summary.currentLives() == null || summary.currentLives() < 0) {
                LOGGER.error("Accounting equip-summary without a valid currentLives: studentId={}, courseId={}, body={}",
                        studentId, courseId, summary);
                throw new AccountingServiceUnavailableException();
            }
            return Optional.of(summary);
        } catch (HttpClientErrorException.NotFound ex) {
            if (isAccountNotFound(ex)) {
                LOGGER.warn("Accounting has no account: studentId={}, courseId={}", studentId, courseId);
                return Optional.empty();
            }
            LOGGER.error("Accounting equip-summary route not found (is app.inventory.queries.enabled on in Accounting "
                    + "and the route published in the Gateway?): studentId={}, courseId={}", studentId, courseId);
            throw new AccountingServiceUnavailableException(ex);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            LOGGER.error("Accounting rejected Mercado's service token (status={}): check APP_CLIENT_SECRET and that the "
                    + "scope of market.service-token.accounting-scope is a need of market-service; studentId={}, "
                    + "courseId={}",
                    ex.getStatusCode().value(), studentId, courseId);
            throw new AccountingServiceUnavailableException(ex);
        } catch (ServiceTokenUnavailableException ex) {
            // Fixed provider text naming a property; never the cause.
            LOGGER.warn("Service token for Accounting unavailable: {}; studentId={}, courseId={}",
                    ex.getMessage(), studentId, courseId);
            throw new AccountingServiceUnavailableException(ex);
        } catch (RestClientException ex) {
            LOGGER.error("Accounting equip-summary failed: studentId={}, courseId={}, error={}",
                    studentId, courseId, ex.getMessage());
            throw new AccountingServiceUnavailableException(ex);
        }
    }

    /**
     * Tells whether a 404 is Accounting's "no account" answer, by its
     * {@code error} code. An unreadable body is not.
     *
     * @param ex the 404 answer
     * @return {@code true} only for {@code error = ACCOUNT_NOT_FOUND}
     */
    private static boolean isAccountNotFound(HttpClientErrorException ex) {
        try {
            return ACCOUNT_NOT_FOUND.equals(ERROR_READER.readTree(ex.getResponseBodyAsString()).path("error").asText());
        } catch (JsonProcessingException unreadable) {
            return false;
        }
    }
}

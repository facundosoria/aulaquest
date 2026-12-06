package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingEconomicOutcomeResponse;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Calls Accounting's private per-attempt economic outcome endpoint through the
 * Gateway.
 */
@Component
public final class GatewayEconomicOutcomeClient implements EconomicOutcomeClient {

    /** Diagnostic logger for Accounting economic-outcome reads. */
    private static final Logger LOGGER =
            LoggerFactory.getLogger(GatewayEconomicOutcomeClient.class);

    /**
     * Default private Accounting route for per-attempt economic outcome reads.
     */
    private static final String DEFAULT_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/challenges/{attemptId}/economic-outcome";

    /** Gateway HTTP transport. */
    private final RestClient client;
    /** Service token provider. */
    private final GatewayServiceTokenProvider tokens;
    /** Private Accounting economic-outcome route. */
    private final String path;
    /** Accounting token audience. */
    private final String serviceId;
    /** Accounting token scope. */
    private final String scope;

    /**
     * Creates the Gateway adapter for Accounting economic-outcome reads.
     * @param gatewayRestClient configured Gateway client
     * @param tokenProvider service token provider
     * @param economicOutcomePath Accounting economic-outcome route
     * @param accountingServiceId token audience
     * @param accountingScope token scope
     */
    public GatewayEconomicOutcomeClient(
            @Qualifier("accountingEconomicOutcomeRestClient") RestClient gatewayRestClient,
            GatewayServiceTokenProvider tokenProvider,
            @Value("${app.accounting.economic-outcome-path:" + DEFAULT_PATH + "}") String economicOutcomePath,
            @Value("${app.accounting.service-id:accounting-service}") String accountingServiceId,
            @Value("${app.accounting.economic-outcome-scope:accounting.account.read}") String accountingScope) {
        this.client = gatewayRestClient;
        this.tokens = tokenProvider;
        this.path = economicOutcomePath;
        this.serviceId = accountingServiceId;
        this.scope = accountingScope;
    }

    @Override
    public Optional<AccountingEconomicOutcomeResponse> fetchEconomicOutcome(
            UUID organizationId, UUID courseId, UUID studentId, UUID attemptId) {
        try {
            String token = organizationId == null
                    ? tokens.tokenFor(serviceId, scope)
                    : tokens.tokenFor(serviceId, scope, organizationId);
            return client.get()
                    .uri(path, courseId, studentId, attemptId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .exchange((request, httpResponse) -> {
                        HttpStatusCode status = httpResponse.getStatusCode();
                        if (!status.is2xxSuccessful()) {
                            LOGGER.warn(
                                    "ACCOUNTING_ECONOMIC_OUTCOME_HTTP_FAILURE attemptId={} status={}",
                                    attemptId, status.value());
                            return Optional.empty();
                        }
                        AccountingEconomicOutcomeResponse body =
                                httpResponse.bodyTo(AccountingEconomicOutcomeResponse.class);
                        if (body == null) {
                            LOGGER.warn(
                                    "ACCOUNTING_ECONOMIC_OUTCOME_EMPTY_BODY attemptId={}",
                                    attemptId);
                            return Optional.empty();
                        }
                        return Optional.of(body);
                    });
        } catch (ServiceTokenUnavailableException exception) {
            LOGGER.warn(
                    "ACCOUNTING_ECONOMIC_OUTCOME_TOKEN_UNAVAILABLE attemptId={} reason=token_unavailable",
                    attemptId);
            return Optional.empty();
        } catch (RestClientException exception) {
            LOGGER.warn(
                    "ACCOUNTING_ECONOMIC_OUTCOME_UNAVAILABLE attemptId={} reason=transport_error",
                    attemptId);
            return Optional.empty();
        } catch (RuntimeException exception) {
            LOGGER.warn(
                    "ACCOUNTING_ECONOMIC_OUTCOME_UNAVAILABLE attemptId={} reason=unexpected_error type={}",
                    attemptId, exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}

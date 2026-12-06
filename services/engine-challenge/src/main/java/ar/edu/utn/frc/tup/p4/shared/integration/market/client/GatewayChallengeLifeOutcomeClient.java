package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.AccountingLifeOutcomeResponse;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Calls Accounting's private per-attempt life outcome endpoint through the Gateway. */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class GatewayChallengeLifeOutcomeClient implements ChallengeLifeOutcomeClient {

    /** Diagnostic logger for Accounting life-outcome reconciliation reads. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayChallengeLifeOutcomeClient.class);

    /** Default private Accounting route for per-attempt life outcome reads. */
    private static final String DEFAULT_PATH =
            "/api/accounting/courses/{courseId}/accounts/{studentId}/challenges/{attemptId}/life-outcome";

    /** Gateway HTTP transport. */
    private final RestClient client;
    /** Service token provider. */
    private final GatewayServiceTokenProvider tokens;
    /** Private Accounting life-outcome route. */
    private final String path;
    /** Accounting token audience. */
    private final String serviceId;
    /** Accounting token scope. */
    private final String scope;

    /**
     * Creates the Gateway adapter for Accounting life-outcome reads.
     *
     * @param gatewayRestClient configured Gateway client
     * @param tokenProvider service token provider
     * @param lifeOutcomePath Accounting life-outcome route
     * @param accountingServiceId token audience
     * @param accountingScope token scope
     */
    public GatewayChallengeLifeOutcomeClient(
            RestClient gatewayRestClient,
            GatewayServiceTokenProvider tokenProvider,
            @Value("${app.accounting.life-outcome-path:" + DEFAULT_PATH + "}") String lifeOutcomePath,
            @Value("${app.accounting.service-id:accounting-service}") String accountingServiceId,
            @Value("${app.accounting.life-outcome-scope:accounting.account.read}") String accountingScope) {
        this.client = gatewayRestClient;
        this.tokens = tokenProvider;
        this.path = lifeOutcomePath;
        this.serviceId = accountingServiceId;
        this.scope = accountingScope;
    }

    @Override
    public Optional<AccountingLifeOutcomeResponse> fetchLifeOutcome(
            UUID organizationId, UUID courseId, UUID studentId, UUID attemptId) {
        try {
            String token = organizationId == null
                    ? tokens.tokenFor(serviceId, scope)
                    : tokens.tokenFor(serviceId, scope, organizationId);
            AccountingLifeOutcomeResponse response = client.get()
                    .uri(path, courseId, studentId, attemptId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(AccountingLifeOutcomeResponse.class);
            return Optional.ofNullable(response);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                LOGGER.debug("ACCOUNTING_LIFE_OUTCOME_NOT_FOUND attemptId={}", attemptId);
                return Optional.empty();
            }
            LOGGER.warn("ACCOUNTING_LIFE_OUTCOME_HTTP_FAILURE attemptId={} status={}",
                    attemptId, exception.getStatusCode().value());
            return Optional.empty();
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            LOGGER.warn("ACCOUNTING_LIFE_OUTCOME_UNAVAILABLE attemptId={} reason={}",
                    attemptId, exception.getMessage());
            return Optional.empty();
        }
    }
}

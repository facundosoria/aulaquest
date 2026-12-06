package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeAccountingGateway;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeAccountingGateway.AccountingRequest;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.HttpBankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the Accounting token end to end through the real token plumbing (US-5193 T09, design AD12): the real
 * shared provider of the authz starter and {@link ServiceTokenConfig} wire both Accounting clients, and a fake Gateway
 * stands in for the users-service token endpoint and for Accounting. Both clients are active at once
 * ({@code market.accounting.client=gateway}, {@code market.messaging.transport=kafka}) and a static
 * {@code ACCOUNTING_SERVICE_TOKEN} is set on purpose, to prove nothing reads it anymore.
 */
class AccountingServiceTokenWiringTest {

    private static final String STATIC_TOKEN = "static-accounting-token";
    private static final String HOLD_ID = "4c6591f7-e766-453b-a68d-d8f6d2f247df";
    private static final String HOLDS_PREFIX = "/api/accounting/holds/";
    private static final String EQUIP_SUMMARY_PREFIX = "/api/accounting/courses/";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Registers the properties bean of the authz starter, as its auto-configuration does. */
    @Configuration
    @EnableConfigurationProperties(AuthzProperties.class)
    static class AuthzPropertiesConfig {
    }

    @RegisterExtension
    final FakeAccountingGateway gateway = new FakeAccountingGateway();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class,
                    ConfigurationPropertiesAutoConfiguration.class))
            .withInitializer(context -> {
                // Hermetic: an exported APP_CLIENT_SECRET or MARKET_ACCOUNTING_* cannot change the outcome.
                context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            })
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withUserConfiguration(HttpClientConfig.class, ClockConfig.class, AuthzPropertiesConfig.class,
                    ServiceTokenProperties.class, ServiceTokenConfig.class, AccountingClientProperties.class,
                    GatewayAccountingEquipSummaryClient.class, HttpBankHoldQueryClient.class);

    @Test
    @DisplayName("Both Accounting clients start without a static token, share one token for accounting-service / "
            + "accounting.account.read and organization A and send it as Bearer, never the static value")
    void bothClientsSendTheAccountingTokenFromTheRealProvider() {
        gateway.answer(EQUIP_SUMMARY_PREFIX, "{\"currentLives\":1,\"reservedLives\":0}");
        gateway.answer(HOLDS_PREFIX, "{\"holdId\":\"" + HOLD_ID + "\",\"orderId\":\"1\","
                + "\"orderType\":\"DIRECT_PURCHASE\",\"amount\":100,\"status\":\"PENDING\"}");

        runner.withPropertyValues(
                        "app.gateway-url=" + gateway.baseUrl(),
                        "market.accounting.client=gateway",
                        "market.messaging.transport=kafka",
                        "authz.service-token.url=" + gateway.baseUrl() + FakeAccountingGateway.TOKEN_PATH,
                        "authz.service-token.client-id=market-service",
                        "authz.service-token.client-secret=a-test-secret",
                        "ACCOUNTING_SERVICE_TOKEN=" + STATIC_TOKEN,
                        "market.accounting.service-token=" + STATIC_TOKEN)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(AccountingEquipSummaryClient.class))
                            .isInstanceOf(GatewayAccountingEquipSummaryClient.class);

                    AccountingEquipSummaryDto summary = CourseCallOrganization.runAs(TestOrganizations.ORG_A,
                            () -> context.getBean(AccountingEquipSummaryClient.class)
                                    .getEquipSummary("COURSE_PROG4_2026", "usr-1").orElseThrow());
                    BankHoldStatus status = context.getBean(BankHoldQueryClient.class)
                            .getHoldStatus(HOLD_ID, TestOrganizations.ORG_A).status();

                    assertThat(summary.currentLives()).isEqualTo(1);
                    assertThat(status).isEqualTo(BankHoldStatus.PENDING);

                    assertThat(gateway.tokenRequestBodies()).hasSize(1);
                    JsonNode tokenRequest = JSON.readTree(gateway.tokenRequestBodies().get(0));
                    assertThat(tokenRequest.path("audience").asText()).isEqualTo("accounting-service");
                    assertThat(tokenRequest.path("scope").asText()).isEqualTo("accounting.account.read");
                    assertThat(tokenRequest.path("client_id").asText()).isEqualTo("market-service");
                    assertThat(tokenRequest.path("organization_id").asText())
                            .isEqualTo(TestOrganizations.ORG_A.toString());

                    String bearer = "Bearer " + gateway.issuedTokens().get(0);
                    assertThat(gateway.accountingRequests())
                            .extracting(AccountingRequest::path)
                            .containsExactly("/api/accounting/courses/COURSE_PROG4_2026/accounts/usr-1/equip-summary",
                                    HOLDS_PREFIX + HOLD_ID);
                    assertThat(gateway.accountingRequests())
                            .extracting(AccountingRequest::authorization)
                            .containsOnly(bearer)
                            .doesNotContain("Bearer " + STATIC_TOKEN);
                });
    }
}

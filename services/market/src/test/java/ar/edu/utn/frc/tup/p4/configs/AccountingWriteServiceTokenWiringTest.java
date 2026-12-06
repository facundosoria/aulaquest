package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeAccountingGateway;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeAccountingGateway.AccountingRequest;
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
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ServiceTokenConfig: Accounting write service token wiring and scope")
class AccountingWriteServiceTokenWiringTest {

    private static final ObjectMapper JSON = new ObjectMapper();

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
                context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            })
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withUserConfiguration(HttpClientConfig.class, ClockConfig.class, AuthzPropertiesConfig.class,
                    ServiceTokenProperties.class, ServiceTokenConfig.class);

    @Test
    @DisplayName("Write token interceptor requests accounting.hold.write scope from the real provider")
    void writeInterceptorRequestsAccountingHoldWriteScope() {
        gateway.answer("/api/accounting/test-write", "{\"status\":\"OK\"}");

        runner.withPropertyValues(
                        "app.gateway-url=" + gateway.baseUrl(),
                        "authz.service-token.url=" + gateway.baseUrl() + FakeAccountingGateway.TOKEN_PATH,
                        "authz.service-token.client-id=market-service",
                        "authz.service-token.client-secret=a-test-secret")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean(ServiceTokenConfig.ACCOUNTING_WRITE_TOKEN_INTERCEPTOR);

                    ClientHttpRequestInterceptor writeInterceptor = context.getBean(
                            ServiceTokenConfig.ACCOUNTING_WRITE_TOKEN_INTERCEPTOR, ClientHttpRequestInterceptor.class);

                    RestClient client = RestClient.builder()
                            .baseUrl(gateway.baseUrl())
                            .requestInterceptor(writeInterceptor)
                            .build();

                    CourseCallOrganization.runAs(TestOrganizations.ORG_A, () ->
                            client.post()
                                    .uri("/api/accounting/test-write")
                                    .retrieve()
                                    .body(String.class));

                    assertThat(gateway.tokenRequestBodies()).hasSize(1);
                    JsonNode tokenRequest = JSON.readTree(gateway.tokenRequestBodies().get(0));
                    assertThat(tokenRequest.path("audience").asText()).isEqualTo("accounting-service");
                    assertThat(tokenRequest.path("scope").asText()).isEqualTo("accounting.hold.write");
                    assertThat(tokenRequest.path("organization_id").asText())
                            .isEqualTo(TestOrganizations.ORG_A.toString());

                    String bearer = "Bearer " + gateway.issuedTokens().get(0);
                    assertThat(gateway.accountingRequests())
                            .extracting(AccountingRequest::authorization)
                            .containsOnly(bearer);
                });
    }

    @Test
    @DisplayName("Configuring custom write scope via market.service-token.accounting-write-scope property")
    void customWriteScopeIsHonored() {
        runner.withPropertyValues("market.service-token.accounting-write-scope=custom.hold.scope")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ServiceTokenProperties properties = context.getBean(ServiceTokenProperties.class);
                    assertThat(properties.getAccountingWriteScope()).isEqualTo("custom.hold.scope");
                    assertThat(properties.getAccountingScope()).isEqualTo("accounting.account.read");
                });
    }
}

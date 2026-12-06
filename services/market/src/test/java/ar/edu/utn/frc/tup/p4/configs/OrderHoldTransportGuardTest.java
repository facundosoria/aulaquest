package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

class OrderHoldTransportGuardTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(OrderHoldClientConfig.class, OrderHoldTransportGuard.class)
            .withBean(HttpClientConfig.GATEWAY_CLIENT_BEAN, RestClient.class, RestClient::create)
            .withBean(AccountingClientProperties.class, AccountingClientProperties::new)
            .withBean(ServiceTokenConfig.ACCOUNTING_WRITE_TOKEN_INTERCEPTOR,
                    ClientHttpRequestInterceptor.class,
                    () -> Mockito.mock(ClientHttpRequestInterceptor.class));

    @Test
    @DisplayName("kafka, the default, starts without a sync client")
    void shouldStart_whenTransportIsKafkaOrMissing() {
        runner.run(context -> assertThat(context).hasNotFailed());
        runner.withPropertyValues("market.holds.orders.transport=kafka")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("http with the gateway client starts")
    void shouldStart_whenTransportIsHttpAndAccountingIsGateway() {
        runner.withPropertyValues("market.holds.orders.transport=http", "market.accounting.client=gateway")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("http with an accounting client that registers no sync client fails the startup")
    void shouldFail_whenTransportIsHttpAndNoClientIsRegistered() {
        runner.withPropertyValues("market.holds.orders.transport=http", "market.accounting.client=gatway")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasMessageContaining("has no OrderHoldSyncClient bean"));
    }

    @Test
    @DisplayName("an unknown transport fails the startup instead of falling back to kafka")
    void shouldFail_whenTransportIsUnknown() {
        runner.withPropertyValues("market.holds.orders.transport=htpp")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasMessageContaining("must be one of"));
    }
}

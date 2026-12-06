package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.clients.impl.HttpOrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderHoldSyncClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link OrderHoldClientConfig} verifying bean registration based on
 * {@code market.holds.orders.transport} and {@code market.accounting.client}.
 */
class OrderHoldClientWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(OrderHoldClientConfig.class)
            .withBean(HttpClientConfig.GATEWAY_CLIENT_BEAN, RestClient.class, RestClient::create)
            .withBean(AccountingClientProperties.class, AccountingClientProperties::new)
            .withBean(ServiceTokenConfig.ACCOUNTING_WRITE_TOKEN_INTERCEPTOR,
                    ClientHttpRequestInterceptor.class,
                    () -> Mockito.mock(ClientHttpRequestInterceptor.class));

    @Test
    @DisplayName("no OrderHoldSyncClient bean registered when transport is kafka")
    void shouldNotRegisterBean_whenTransportIsKafka() {
        runner.withPropertyValues("market.holds.orders.transport=kafka")
                .run(context -> assertThat(context).doesNotHaveBean(OrderHoldSyncClient.class));
    }

    @Test
    @DisplayName("no OrderHoldSyncClient bean registered when transport property is missing (defaults to kafka)")
    void shouldNotRegisterBean_whenTransportPropertyIsMissing() {
        runner.run(context -> assertThat(context).doesNotHaveBean(OrderHoldSyncClient.class));
    }

    @Test
    @DisplayName("registers HttpOrderHoldSyncClient when transport is http and accounting client is gateway")
    void shouldRegisterHttpOrderHoldSyncClient_whenTransportIsHttpAndAccountingIsGateway() {
        runner.withPropertyValues(
                        "market.holds.orders.transport=http",
                        "market.accounting.client=gateway")
                .run(context -> {
                    assertThat(context).hasSingleBean(OrderHoldSyncClient.class);
                    assertThat(context.getBean(OrderHoldSyncClient.class))
                            .isInstanceOf(HttpOrderHoldSyncClient.class);
                });
    }

    @Test
    @DisplayName("registers MockOrderHoldSyncClient when transport is http and accounting client is mock")
    void shouldRegisterMockOrderHoldSyncClient_whenTransportIsHttpAndAccountingIsMock() {
        runner.withPropertyValues(
                        "market.holds.orders.transport=http",
                        "market.accounting.client=mock")
                .run(context -> {
                    assertThat(context).hasSingleBean(OrderHoldSyncClient.class);
                    assertThat(context.getBean(OrderHoldSyncClient.class))
                            .isInstanceOf(MockOrderHoldSyncClient.class);
                });
    }

    @Test
    @DisplayName("registers MockOrderHoldSyncClient when transport is explicitly mock")
    void shouldRegisterMockOrderHoldSyncClient_whenTransportIsMock() {
        runner.withPropertyValues("market.holds.orders.transport=mock")
                .run(context -> {
                    assertThat(context).hasSingleBean(OrderHoldSyncClient.class);
                    assertThat(context.getBean(OrderHoldSyncClient.class))
                            .isInstanceOf(MockOrderHoldSyncClient.class);
                });
    }
}

package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.clients.impl.HttpOrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankBalances;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderHoldSyncClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

/**
 * Configuration and wiring for {@link OrderHoldSyncClient} based on transport
 * ({@code market.holds.orders.transport}) and Accounting collaborator mode
 * ({@code market.accounting.client}).
 */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class OrderHoldClientConfig {

    /**
     * Configuration active when HTTP transport is selected.
     */
    @Configuration
    @ConditionalOnProperty(name = "market.holds.orders.transport", havingValue = "http")
    static class HttpTransportConfiguration {

        /**
         * Real HTTP client calling Accounting through the API Gateway with
         * write token scope.
         *
         * @param gatewayRestClient shared gateway REST client
         * @param properties Accounting client properties
         * @param accountingUrlOverride optional base URL override
         * @param tokenInterceptor write token interceptor
         * @return configured {@link HttpOrderHoldSyncClient}
         */
        @Bean
        @ConditionalOnProperty(name = "market.accounting.client", havingValue = "gateway")
        public OrderHoldSyncClient httpOrderHoldSyncClient(
                @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
                AccountingClientProperties properties,
                @Value("${app.accounting.url:}") String accountingUrlOverride,
                @Qualifier(ServiceTokenConfig.ACCOUNTING_WRITE_TOKEN_INTERCEPTOR)
                ClientHttpRequestInterceptor tokenInterceptor) {
            return new HttpOrderHoldSyncClient(gatewayRestClient, properties, accountingUrlOverride, tokenInterceptor);
        }

        /**
         * Mock adapter used when HTTP transport is selected in a mock/dev environment.
         *
         * @param balances optional in-memory bank balances collaborator
         * @return configured {@link MockOrderHoldSyncClient}
         */
        @Bean
        @ConditionalOnProperty(name = "market.accounting.client", havingValue = "mock", matchIfMissing = true)
        public OrderHoldSyncClient mockHttpOrderHoldSyncClient(
                @Autowired(required = false) MockBankBalances balances) {
            return new MockOrderHoldSyncClient(balances);
        }
    }

    /**
     * Configuration active when mock transport is explicitly selected.
     */
    @Configuration
    @ConditionalOnProperty(name = "market.holds.orders.transport", havingValue = "mock")
    static class MockTransportConfiguration {

        /**
         * Mock adapter when transport is explicitly set to mock.
         *
         * @param balances optional in-memory bank balances collaborator
         * @return configured {@link MockOrderHoldSyncClient}
         */
        @Bean
        public OrderHoldSyncClient mockOrderHoldSyncClient(
                @Autowired(required = false) MockBankBalances balances) {
            return new MockOrderHoldSyncClient(balances);
        }
    }
}

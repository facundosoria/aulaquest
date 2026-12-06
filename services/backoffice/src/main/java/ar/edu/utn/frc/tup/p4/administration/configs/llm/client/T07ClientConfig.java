package ar.edu.utn.frc.tup.p4.administration.configs.llm.client;

import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07RestClientFactory;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import lombok.NoArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * HTTP client to llm-service (T07) admin endpoints, task 04-T1. Only with
 * app.integration.t07.enabled=true; otherwise the Default* stubs answer.
 * Real clients inject it as a field named {@code t07RestClient}.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(T07ClientProperties.class)
@NoArgsConstructor
public class T07ClientConfig {

    /** Name of the RestClient bean of T07; the injection uses it. */
    public static final String T07_REST_CLIENT = "t07RestClient";

    /**
     * Declares the RestClient; fails the startup without a service client.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL of the Gateway
     * @param t07 settings of the T07 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client to the T07 admin endpoints
     */
    @Bean(T07_REST_CLIENT)
    @ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "true")
    public RestClient t07RestClient(ManagedRestClientBuilders builders, T01ClientProperties gateway,
            T07ClientProperties t07, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException("app.integration.service-client.client-id and client-secret "
                    + "must be set when app.integration.t07.enabled=true");
        }
        return T07RestClientFactory.create(builders.create(), gateway.getBaseUrl(), t07, tokenProvider);
    }
}

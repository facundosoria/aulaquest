package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.common.integration.ClientCredentialsTokenProvider;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;

/**
 * Service token of the Backoffice for micro-to-micro calls through the
 * Gateway (Skill Hub micro-to-micro-calls-with-a-service-token). It only
 * calls the token endpoint the first time a client needs a token.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ServiceClientProperties.class)
@NoArgsConstructor
public class ServiceTokenConfig {

    /**
     * Declares the cached client_credentials token provider.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL and timeouts of the Gateway
     * @param serviceClient client id, secret and token endpoint
     * @param objectMapper mapper of the token bodies
     * @return the provider shared by every outbound client
     */
    @Bean
    public ServiceTokenProvider serviceTokenProvider(ManagedRestClientBuilders builders,
            T01ClientProperties gateway, ServiceClientProperties serviceClient, ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(gateway.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(gateway.getReadTimeoutMs()));
        RestClient gatewayClient = builders.create()
                .baseUrl(gateway.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
        return new ClientCredentialsTokenProvider(gatewayClient, serviceClient, objectMapper, Clock.systemUTC());
    }
}

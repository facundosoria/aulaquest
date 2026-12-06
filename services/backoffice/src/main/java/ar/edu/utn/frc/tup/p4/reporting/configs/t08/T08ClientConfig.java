package ar.edu.utn.frc.tup.p4.reporting.configs.t08;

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
 * HTTP client to accounting-service (T08) for the lives of one student
 * (reporting.t08-lives.enabled). With the flag off the client is not created
 * and the panel never calls T08.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(T08ClientProperties.class)
@NoArgsConstructor
public class T08ClientConfig {

    /** Name of the RestClient bean of the T08 lives read. */
    public static final String T08_LIVES_REST_CLIENT = "t08LivesRestClient";

    /**
     * Declares the lives client; fails the startup without a service client.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL of the Gateway
     * @param t08 settings of the T08 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client to the accounting-service lives read
     */
    @Bean(T08_LIVES_REST_CLIENT)
    @ConditionalOnProperty(name = "reporting.t08-lives.enabled", havingValue = "true")
    public RestClient t08LivesRestClient(ManagedRestClientBuilders builders, T01ClientProperties gateway,
            T08ClientProperties t08, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException("app.integration.service-client.client-id and client-secret "
                    + "must be set when reporting.t08-lives.enabled=true");
        }
        return T08RestClientFactory.createForLives(builders.create(), gateway.getBaseUrl(), t08, tokenProvider);
    }
}

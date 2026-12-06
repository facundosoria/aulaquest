package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.config.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * HTTP client wiring isolated from the other Gateway integrations.
 */
@Configuration
@ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "http")
public class TutorHttpConfiguration {

    /** Name of the LLM-specific RestClient bean. */
    public static final String CLIENT_BEAN = "tutorRestClient";

    /**
     * Builds an observed client with the timeout required by the LLM contract.
     * @param builder Spring-managed and tracing-aware builder
     * @param serviceProperties Gateway location
     * @param tutorProperties tutor timeouts
     * @return configured tutor client
     */
    @Bean(CLIENT_BEAN)
    RestClient tutorRestClient(RestClient.Builder builder, ServiceClientProperties serviceProperties,
            TutorClientProperties tutorProperties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(tutorProperties.connectTimeout());
        requestFactory.setReadTimeout(tutorProperties.readTimeout());
        return builder.baseUrl(serviceProperties.gatewayUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .build();
    }
}

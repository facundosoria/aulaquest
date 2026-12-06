package ar.edu.utn.frc.tup.p4.assistant.infrastructure;

import ar.edu.utn.frc.tup.p4.config.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Registers the assistant properties and, when the real LLM client is configured, a gateway client with the long
 * read timeout a stream needs.
 */
@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
@SuppressWarnings("PMD.CommentSize")
public class AssistantHttpConfiguration {

    /** Name of the assistant RestClient bean. */
    public static final String CLIENT_BEAN = "assistantRestClient";

    /** Name of the RestClient bean of the student-key mode query. */
    public static final String STUDENT_KEY_CLIENT_BEAN = "studentKeyModeRestClient";

    /**
     * Builds the gateway client of the assistant.
     * @param builder Spring-managed builder
     * @param serviceProperties gateway location
     * @param assistantProperties timeouts
     * @return the client
     */
    @Bean(CLIENT_BEAN)
    @ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "http")
    RestClient assistantRestClient(RestClient.Builder builder, ServiceClientProperties serviceProperties,
            AssistantProperties assistantProperties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(assistantProperties.http().connectTimeout());
        factory.setReadTimeout(assistantProperties.http().readTimeout());
        return builder.baseUrl(serviceProperties.gatewayUrl()).requestFactory(factory)
                .requestInterceptor(new RequestIdPropagationInterceptor()).build();
    }

    /**
     * Builds the gateway client of the student-key mode query, with a short timeout: opening an attempt must
     * not wait for the llm service.
     * @param builder Spring-managed builder
     * @param serviceProperties gateway location
     * @param assistantProperties timeouts
     * @return the client
     */
    @Bean(STUDENT_KEY_CLIENT_BEAN)
    @ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "http")
    RestClient studentKeyModeRestClient(RestClient.Builder builder, ServiceClientProperties serviceProperties,
            AssistantProperties assistantProperties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(assistantProperties.http().studentKeyModeTimeout());
        factory.setReadTimeout(assistantProperties.http().studentKeyModeTimeout());
        return builder.baseUrl(serviceProperties.gatewayUrl()).requestFactory(factory)
                .requestInterceptor(new RequestIdPropagationInterceptor()).build();
    }
}

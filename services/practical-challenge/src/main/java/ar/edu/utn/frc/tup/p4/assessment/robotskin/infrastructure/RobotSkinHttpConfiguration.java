package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import ar.edu.utn.frc.tup.p4.config.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** HTTP client of the robot-skin bridge, with its own short timeouts so a slow peer never holds a session. */
@SuppressWarnings("PMD.CommentSize")
@Configuration
@EnableConfigurationProperties(RobotSkinProperties.class)
public class RobotSkinHttpConfiguration {

    /** Name of the robot-skin RestClient bean. */
    public static final String CLIENT_BEAN = "robotSkinRestClient";

    /**
     * Builds the client pointed at the gateway.
     * @param builder Spring-managed and tracing-aware builder
     * @param serviceProperties gateway location
     * @param properties bridge timeouts
     * @return configured client
     */
    @Bean(CLIENT_BEAN)
    RestClient robotSkinRestClient(RestClient.Builder builder, ServiceClientProperties serviceProperties,
            RobotSkinProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder.baseUrl(serviceProperties.gatewayUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .build();
    }
}

package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.config.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * HTTP client of the course teaching-membership boundary (issue #76), isolated
 * from the other Gateway integrations.
 */
@Configuration
@EnableConfigurationProperties(TeachingMembershipProperties.class)
public class CourseHttpConfiguration {

    /** Name of the course-specific RestClient bean. */
    public static final String CLIENT_BEAN = "courseRestClient";

    /**
     * Builds an observed client with the short timeout of the evidence read path.
     * @param builder Spring-managed and tracing-aware builder
     * @param serviceProperties Gateway location
     * @param courseProperties course boundary timeouts
     * @return configured course client
     */
    @Bean(CLIENT_BEAN)
    RestClient courseRestClient(RestClient.Builder builder, ServiceClientProperties serviceProperties,
            TeachingMembershipProperties courseProperties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(courseProperties.connectTimeout());
        requestFactory.setReadTimeout(courseProperties.readTimeout());
        return builder.baseUrl(serviceProperties.gatewayUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .build();
    }
}

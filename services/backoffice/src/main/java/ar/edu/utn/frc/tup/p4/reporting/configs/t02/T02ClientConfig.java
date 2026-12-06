package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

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
 * HTTP clients to course-service (T02), one per scope: the teacher membership
 * of a course (reporting.access.t02-membership-enabled) and the effective
 * configuration of a cohort (reporting.access.t02-course-config-enabled).
 * With a flag off its client is not created and the fallback adapter answers.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(T02ClientProperties.class)
@NoArgsConstructor
public class T02ClientConfig {

    /** Name of the RestClient bean of T02; the adapter injects it by this name. */
    public static final String T02_REST_CLIENT = "t02RestClient";

    /** Name of the RestClient bean of the T02 cohort configuration. */
    public static final String T02_COURSE_CONFIG_REST_CLIENT = "t02CourseConfigRestClient";

    /**
     * Declares the RestClient; fails the startup without a service client.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL of the Gateway
     * @param t02 settings of the T02 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client to the course-service membership lookup
     */
    @Bean(T02_REST_CLIENT)
    @ConditionalOnProperty(name = "reporting.access.t02-membership-enabled", havingValue = "true")
    public RestClient t02RestClient(ManagedRestClientBuilders builders, T01ClientProperties gateway,
            T02ClientProperties t02, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException("app.integration.service-client.client-id and client-secret "
                    + "must be set when reporting.access.t02-membership-enabled=true");
        }
        return T02RestClientFactory.create(builders.create(), gateway.getBaseUrl(), t02, tokenProvider);
    }

    /**
     * Declares the cohort configuration client; fails without a service client.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL of the Gateway
     * @param t02 settings of the T02 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client to the course-service cohort configuration read
     */
    @Bean(T02_COURSE_CONFIG_REST_CLIENT)
    @ConditionalOnProperty(name = "reporting.access.t02-course-config-enabled", havingValue = "true")
    public RestClient t02CourseConfigRestClient(ManagedRestClientBuilders builders, T01ClientProperties gateway,
            T02ClientProperties t02, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException("app.integration.service-client.client-id and client-secret "
                    + "must be set when reporting.access.t02-course-config-enabled=true");
        }
        return T02RestClientFactory.createForCourseConfig(builders.create(), gateway.getBaseUrl(), t02,
                tokenProvider);
    }
}

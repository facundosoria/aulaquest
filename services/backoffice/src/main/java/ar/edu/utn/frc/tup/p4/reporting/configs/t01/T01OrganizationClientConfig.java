package ar.edu.utn.frc.tup.p4.reporting.configs.t01;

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
 * HTTP client to users-service (T01) that reads the name of an organization
 * (reporting.access.t01-organization-name-enabled). With the flag off the
 * client is not created and the no-op port answers: no name, no call.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({T01UsersClientProperties.class, T01OrganizationClientProperties.class})
@NoArgsConstructor
public class T01OrganizationClientConfig {

    /** Name of the RestClient bean; the adapter injects it by this name. */
    public static final String T01_ORGANIZATION_REST_CLIENT =
            "t01OrganizationRestClient";

    /**
     * Declares the RestClient; fails the startup without a service client.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL of the Gateway
     * @param users shared settings of the clients to users-service
     * @param tokenProvider source of the Backoffice service token
     * @return the client to the organization lookup of users-service
     */
    @Bean(T01_ORGANIZATION_REST_CLIENT)
    @ConditionalOnProperty(
            name = "reporting.access.t01-organization-name-enabled",
            havingValue = "true")
    public RestClient t01OrganizationRestClient(
            final ManagedRestClientBuilders builders,
            final T01ClientProperties gateway,
            final T01UsersClientProperties users,
            final ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException(
                    "app.integration.service-client.client-id and "
                    + "client-secret must be set when "
                    + "reporting.access.t01-organization-name-enabled=true");
        }
        return T01OrganizationRestClientFactory.create(builders.create(),
                gateway.getBaseUrl(), users);
    }
}

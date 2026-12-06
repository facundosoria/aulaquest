package ar.edu.utn.frc.tup.p4.reporting.configs.names;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import lombok.NoArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the clients of the export names adapter (#254), only with
 * reporting.export.names-enabled: off, the exports keep their neutral labels
 * and nothing is called.
 */
// The @param of every bean dependency exceeds PMD CommentSize; Checkstyle requires them.
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ExportNamesProperties.class, T01UsersClientProperties.class})
@NoArgsConstructor
public class ExportNamesClientConfig {

    /** Switch of the names lookup. */
    public static final String ENABLED_PROPERTY = "reporting.export.names-enabled";

    /**
     * Clients of users-service and course-service; fails without a service client.
     * @param builders managed RestClient builders
     * @param gateway Gateway settings
     * @param t01 settings of users-service
     * @param t02 settings of course-service
     * @param tokenProvider provider of the service tokens
     * @return the two clients
     */
    @Bean
    @ConditionalOnProperty(name = ENABLED_PROPERTY, havingValue = "true")
    public ExportNameClients exportNameClients(ManagedRestClientBuilders builders, T01ClientProperties gateway,
            T01UsersClientProperties t01, T02ClientProperties t02, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException("app.integration.service-client.client-id and client-secret "
                    + "must be set when " + ENABLED_PROPERTY + "=true");
        }
        return ExportNamesRestClientFactory.create(builders::create, gateway.getBaseUrl(), t01, t02,
                tokenProvider);
    }
}

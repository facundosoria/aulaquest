package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Supplies a harmless service identity for full application tests with authorization disabled. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "authz", name = "mode", havingValue = "off")
public class TestAuthzProviderConfiguration {

    /**
     * Returns a stable token for local tests that exercise outbound service clients.
     * @return test-only service token provider
     */
    @Bean
    @ConditionalOnMissingBean(ServiceTokenProvider.class)
    ServiceTokenProvider testServiceTokenProvider() {
        return (audience, scopes, onBehalfOf, organizationId) -> "test-service-token";
    }
}

package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Supplies the shared token-provider contract when local profiles have no gateway credentials configured. */
@Configuration(proxyBeanMethods = false)
@Profile("!prod")
// Solo con la URL vacia: un havingValue vacio se cumpliria tambien con una URL real y taparia al provider del starter.
@ConditionalOnExpression("'${authz.service-token.url:}'.isEmpty()")
public class ServiceTokenFallbackConfig {

    /**
     * Fails closed when local profiles have no token endpoint.
     *
     * @return a provider that reports unavailable without contacting another service
     */
    @Bean
    @ConditionalOnMissingBean(ServiceTokenProvider.class)
    public ServiceTokenProvider unavailableSharedTokenProvider() {
        return (audience, scopes, onBehalfOf, organizationId) -> {
            throw new ServiceTokenUnavailableException();
        };
    }
}

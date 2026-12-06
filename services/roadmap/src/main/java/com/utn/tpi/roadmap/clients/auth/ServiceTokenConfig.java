package com.utn.tpi.roadmap.clients.auth;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.HttpServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Clock;

/**
 * Publishes the shared service-token provider behind the outbound breaker.
 * The starter backs off from its own bean, which has no breaker and refuses
 * to boot with the blank credentials left by a missing M2M secret.
 */
@Configuration(proxyBeanMethods = false)
public class ServiceTokenConfig {

    /**
     * Creates the provider; without credentials, one that is always unavailable.
     * @param properties {@code authz.*} settings
     * @param builder Spring HTTP builder
     * @param resilience outbound breaker per destination
     * @param meters metrics registry of the provider
     * @return provider used by every outgoing call
     */
    @Bean
    public ServiceTokenProvider serviceTokenProvider(AuthzProperties properties, RestClient.Builder builder,
                                                     OutboundResilience resilience, MeterRegistry meters) {
        AuthzProperties.ServiceToken settings = properties.getServiceToken();
        if (configured(settings)) {
            RestClient client = resilience.client(builder, properties.getReadTimeout(), OutboundDestination.AUTH)
                    .build();
            return new HttpServiceTokenProvider(client, settings, Clock.systemUTC(), meters);
        }
        // Permission lookups need a token: a mode that uses them must fail at boot.
        if (properties.getMode() != AuthzProperties.Mode.OFF) {
            throw new IllegalStateException("authz.service-token.* is required when authz.mode is not off");
        }
        return (audience, scopes, onBehalfOf, organizationId) -> {
            throw new ServiceTokenUnavailableException();
        };
    }

    private static boolean configured(AuthzProperties.ServiceToken settings) {
        return StringUtils.hasText(settings.getUrl()) && StringUtils.hasText(settings.getClientId())
                && StringUtils.hasText(settings.getClientSecret());
    }
}

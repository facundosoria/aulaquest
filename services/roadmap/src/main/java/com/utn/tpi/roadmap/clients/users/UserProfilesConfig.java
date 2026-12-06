package com.utn.tpi.roadmap.clients.users;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de perfiles de Users (HU-24, T-24.3).
 * El doble vive en {@code src/test} y solo existe con {@code mode=stub}.
 */
@Configuration(proxyBeanMethods = false)
public class UserProfilesConfig {

    /**
     * Arma el cliente HTTP, con el timeout configurado.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de perfiles
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.user-profiles", name = "mode", havingValue = "http")
    public UserProfilesClient httpUserProfilesClient(RestClient.Builder builder, OutboundResilience resilience,
                                                     UserProfilesProperties properties,
                                                     TechnicalTokenProvider tokenProvider) {
        return new HttpUserProfilesClient(resilience.client(builder, properties.timeout(), OutboundDestination.USERS),
                properties, tokenProvider);
    }
}

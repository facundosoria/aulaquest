package com.utn.tpi.roadmap.clients.accounting;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de acreditación del cofre. El doble vive en {@code src/test}
 * y solo existe con {@code mode=stub}.
 */
@Configuration(proxyBeanMethods = false)
public class ChestRewardConfig {

    /**
     * Arma el cliente HTTP con su timeout y el breaker de Accounting.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de acreditación
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.chest-reward", name = "mode", havingValue = "http")
    public ChestRewardClient httpChestRewardClient(RestClient.Builder builder, OutboundResilience resilience,
                                                   ChestRewardProperties properties,
                                                   TechnicalTokenProvider tokenProvider) {
        return new HttpChestRewardClient(
                resilience.client(builder, properties.timeout(), OutboundDestination.ACCOUNTING).build(), properties,
                tokenProvider);
    }
}

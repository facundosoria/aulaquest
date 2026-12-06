package com.utn.tpi.roadmap.clients.accounting;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente del lote de vidas perdidas de Accounting (HU-25, T-25.2).
 * El doble vive en {@code src/test} y solo existe con {@code mode=stub}.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class LostLivesConfig {

    /**
     * Arma el cliente HTTP con el timeout configurado. La correlación la agrega
     * el customizer compartido de todos los clientes salientes.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de vidas perdidas
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.lost-lives", name = "mode", havingValue = "http")
    public LostLivesClient httpLostLivesClient(RestClient.Builder builder, OutboundResilience resilience, LostLivesProperties properties,
                                               TechnicalTokenProvider tokenProvider) {
        return new HttpLostLivesClient(
                resilience.client(builder, properties.timeout(), OutboundDestination.ACCOUNTING), properties, tokenProvider);
    }
}

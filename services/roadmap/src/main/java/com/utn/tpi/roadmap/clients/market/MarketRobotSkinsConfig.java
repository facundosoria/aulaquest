package com.utn.tpi.roadmap.clients.market;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de skins de robot de Market. Siempre es el adaptador HTTP:
 * los tests lo reemplazan con un doble de Mockito.
 */
@Configuration(proxyBeanMethods = false)
public class MarketRobotSkinsConfig {

    /**
     * Arma el cliente HTTP con su timeout y el breaker de Market.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de posesión de skins
     */
    @Bean
    public MarketRobotSkinsClient httpMarketRobotSkinsClient(RestClient.Builder builder,
                                                             OutboundResilience resilience,
                                                             MarketRobotSkinsProperties properties,
                                                             TechnicalTokenProvider tokenProvider) {
        return new HttpMarketRobotSkinsClient(
                resilience.client(builder, properties.timeout(), OutboundDestination.MARKET).build(),
                properties, tokenProvider);
    }
}

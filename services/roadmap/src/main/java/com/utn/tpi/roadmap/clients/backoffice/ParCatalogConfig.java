package com.utn.tpi.roadmap.clients.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de parámetros PAR de Backoffice.
 * Los consumidores dependen de {@link ParCatalogClient}, nunca de
 * la implementación: los valores se cachean y se refrescan por evento.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class ParCatalogConfig {

    /**
     * Arma el cliente HTTP de parámetros (contrato T12).
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa del cliente
     * @param objectMapper mapper para el JSON crudo
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de parámetros
     */
    @Bean
    public ParCatalogClient parCatalogClient(RestClient.Builder builder, OutboundResilience resilience, ParCatalogProperties properties,
                                             ObjectMapper objectMapper,
                                             TechnicalTokenProvider tokenProvider) {
        return new HttpParCatalogClient(withTimeout(builder, resilience, properties), properties, objectMapper, tokenProvider);
    }

    /**
     * Clona el builder con el timeout configurado para los parámetros PAR.
     * Sin timeout, un Backoffice que no responde bloquea el arranque y las
     * consultas de parámetros en vez de degradar a indisponibilidad.
     * @param builder constructor recibido
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @return builder con timeout de conexión y de lectura
     */
    private static RestClient.Builder withTimeout(RestClient.Builder builder,
            OutboundResilience resilience, ParCatalogProperties properties) {
        return resilience.client(builder, properties.timeout(), OutboundDestination.BACKOFFICE);
    }
}

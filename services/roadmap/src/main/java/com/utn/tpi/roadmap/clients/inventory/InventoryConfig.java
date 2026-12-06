package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de Inventario (T-09.5: siempre el adaptador HTTP;
 * ya no hay modo stub).
 * Los consumidores dependen de {@link InventoryClient}, nunca de la
 * implementación. El modo HTTP requiere un proveedor de token técnico
 * configurado por la integración con Gateway/Users.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class InventoryConfig {

    /**
     * Arma el adaptador HTTP hacia Accounting por API Gateway con timeout
     * explícito. La correlación la agrega el customizer compartido.
     * @param builder constructor de RestClient
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa, incluido el timeout
     * @param tokenProvider token técnico propio de Roadmap
     * @return cliente HTTP con caché y degradación
     */
    @Bean
    public InventoryClient httpInventoryClient(RestClient.Builder builder, OutboundResilience resilience,
                                               InventoryProperties properties,
                                               TechnicalTokenProvider tokenProvider) {
        return new HttpInventoryClient(withTimeout(builder, resilience, properties), properties, tokenProvider);
    }

    /**
     * Clona el builder con un timeout de conexión y de lectura. Sin timeout, un
     * Accounting que no responde deja colgada la request del Gate en vez de
     * degradar a indisponibilidad.
     * @param builder constructor recibido
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @return builder con timeout
     */
    private static RestClient.Builder withTimeout(RestClient.Builder builder,
            OutboundResilience resilience, InventoryProperties properties) {
        return resilience.client(builder, properties.timeout(), OutboundDestination.ACCOUNTING);
    }
}

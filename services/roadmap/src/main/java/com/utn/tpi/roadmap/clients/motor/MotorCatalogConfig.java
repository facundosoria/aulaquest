package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de catálogo del Motor.
 * Los consumidores dependen de {@link MotorCatalogClient}, nunca de
 * la implementación: elegir el doble pendiente (HU-01, T-01.1) con
 * {@code app.clients.motor.mode=stub} no toca a HU-01.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class MotorCatalogConfig {

    /**
     * Arma el cliente HTTP del catálogo (T-01.8). El timeout se aplica
     * sobre un clon del builder para no alterar a los demás clientes.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa del cliente
     * @param tokenProvider proveedor del token técnico de Roadmap
     * @return el cliente de catálogo
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.motor", name = "mode", havingValue = "http",
            matchIfMissing = true)
    public MotorCatalogClient httpMotorCatalogClient(RestClient.Builder builder, OutboundResilience resilience,
                                                     MotorCatalogProperties properties,
                                                     TechnicalTokenProvider tokenProvider) {
        return new HttpMotorCatalogClient(
                resilience.client(builder, properties.timeout(), OutboundDestination.MOTOR), properties, tokenProvider);
    }

    /**
     * Arma el cliente HTTP de las notas de la cohorte, con la misma base y
     * audience que el catálogo, y su propio scope, timeout y breaker: una
     * consulta de notas lenta no abre el circuito del catálogo.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties base y audience del Motor
     * @param grades ruta, scope y timeout de las notas
     * @param tokenProvider proveedor del token técnico de Roadmap
     * @return el cliente de notas
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.motor", name = "mode", havingValue = "http",
            matchIfMissing = true)
    public MotorGradesClient httpMotorGradesClient(RestClient.Builder builder, OutboundResilience resilience,
                                                   MotorCatalogProperties properties, MotorGradesProperties grades,
                                                   TechnicalTokenProvider tokenProvider) {
        return new HttpMotorGradesClient(
                resilience.client(builder, grades.timeout(), OutboundDestination.MOTOR_GRADES),
                properties, grades, tokenProvider);
    }

    /**
     * Arma el cliente HTTP de "¿el próximo intento arriesga una vida?" (#438), con la
     * misma base y audience que el catálogo, y su propio scope y timeout. El gate y el
     * lote del mapa usan breakers distintos: un lote lento no corta el gate.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties base y audience del Motor
     * @param stakes ruta, scope y timeout de la consulta
     * @param tokenProvider proveedor del token técnico de Roadmap
     * @return el cliente de la consulta
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.motor", name = "mode", havingValue = "http",
            matchIfMissing = true)
    public MotorAttemptStakesClient httpMotorAttemptStakesClient(RestClient.Builder builder,
                                                                 OutboundResilience resilience,
                                                                 MotorCatalogProperties properties,
                                                                 MotorAttemptStakesProperties stakes,
                                                                 TechnicalTokenProvider tokenProvider) {
        return new HttpMotorAttemptStakesClient(
                resilience.client(builder, stakes.timeout(), OutboundDestination.MOTOR_ATTEMPT_STAKES),
                resilience.client(builder, stakes.timeout(), OutboundDestination.MOTOR_ATTEMPT_STAKES_BATCH),
                properties, stakes, tokenProvider);
    }
}

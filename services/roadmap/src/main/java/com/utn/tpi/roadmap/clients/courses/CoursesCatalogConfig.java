package com.utn.tpi.roadmap.clients.courses;

import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de pertenencia por cohorte de Courses.
 * Los consumidores dependen de {@link CohortOwnershipClient}, nunca de
 * la implementación. El material se lee con {@link CoursesMaterialClient}
 * (T-04.2), que tiene su propia configuración.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class CoursesCatalogConfig {

    /**
     * Arma el cliente HTTP M2M de pertenencia por cohorte contra Courses.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa del cliente
     * @param tokenProvider token técnico propio de Roadmap
     * @param localEvidence datos locales que confirman una cohorte si Courses falla
     * @return el cliente de pertenencia
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.courses", name = "mode", havingValue = "http", matchIfMissing = true)
    public CohortOwnershipClient httpCohortOwnershipClient(RestClient.Builder builder, OutboundResilience resilience,
                                                           CoursesCatalogProperties properties,
                                                           TechnicalTokenProvider tokenProvider,
                                                           ObjectProvider<CohortLocalEvidence> localEvidence) {
        return new HttpCohortOwnershipClient(withTimeout(builder, resilience, properties), properties, tokenProvider,
                Ticker.systemTicker(), localEvidence.getIfAvailable(() -> CohortLocalEvidence.NONE));
    }

    /**
     * Arma el cliente HTTP M2M de la política de IA de la cohorte (#332).
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa del cliente
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de la política de IA
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.courses", name = "mode", havingValue = "http", matchIfMissing = true)
    public CourseAiPolicyClient httpCourseAiPolicyClient(RestClient.Builder builder, OutboundResilience resilience,
                                                         CoursesCatalogProperties properties,
                                                         TechnicalTokenProvider tokenProvider) {
        return new HttpCourseAiPolicyClient(withTimeout(builder, resilience, properties), properties, tokenProvider);
    }

    /**
     * Clona el builder con el timeout configurado para ambos clientes de Courses.
     * Sin timeout, un Course que no responde bloquea la elegibilidad en vez de
     * degradar a indisponibilidad.
     * @param builder constructor recibido
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @return builder con timeout de conexión y de lectura
     */
    private static RestClient.Builder withTimeout(RestClient.Builder builder,
            OutboundResilience resilience, CoursesCatalogProperties properties) {
        return resilience.client(builder, properties.timeout(), OutboundDestination.COURSES);
    }
}

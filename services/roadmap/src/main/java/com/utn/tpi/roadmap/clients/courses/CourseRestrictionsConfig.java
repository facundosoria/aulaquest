package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de restricciones de sección de Courses (HU-44, T-44.1).
 * El doble vive en {@code src/test} y solo existe con {@code mode=stub}.
 */
@Configuration(proxyBeanMethods = false)
public class CourseRestrictionsConfig {

    /**
     * Arma el cliente HTTP, con el timeout configurado.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de restricciones
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-restrictions", name = "mode", havingValue = "http")
    public CourseRestrictionsClient httpCourseRestrictionsClient(RestClient.Builder builder, OutboundResilience resilience,
                                                                 CourseRestrictionsProperties properties,
                                                                 TechnicalTokenProvider tokenProvider) {
        return new HttpCourseRestrictionsClient(
                resilience.client(builder, properties.timeout(), OutboundDestination.COURSES), properties, tokenProvider);
    }
}

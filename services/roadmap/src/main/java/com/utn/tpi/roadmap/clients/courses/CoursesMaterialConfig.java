package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente de material de Courses por lote (P-11.6).
 * El doble vive en {@code src/test} y solo existe con {@code mode=stub}.
 */
@Configuration(proxyBeanMethods = false)
public class CoursesMaterialConfig {

    /**
     * Arma el cliente HTTP, con el timeout configurado.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de material
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-materials", name = "mode", havingValue = "http")
    public CoursesMaterialClient httpCoursesMaterialClient(RestClient.Builder builder, OutboundResilience resilience,
                                                           CoursesMaterialProperties properties,
                                                           TechnicalTokenProvider tokenProvider) {
        return new HttpCoursesMaterialClient(resilience.client(builder, properties.timeout(), OutboundDestination.COURSES),
                properties, tokenProvider);
    }
}

package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Publica el cliente del lote de participantes de Courses (fallback pull de
 * matrícula, HU-48 T9). El doble vive en {@code src/test} y solo existe con
 * {@code mode=stub}.
 */
@Configuration(proxyBeanMethods = false)
public class CourseParticipantsConfig {

    /**
     * Arma el cliente HTTP, con el timeout configurado.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @return el cliente de participantes
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-participants", name = "mode", havingValue = "http")
    public CourseParticipantsClient httpCourseParticipantsClient(RestClient.Builder builder, OutboundResilience resilience,
                                                                 CourseParticipantsProperties properties,
                                                                 TechnicalTokenProvider tokenProvider) {
        return new HttpCourseParticipantsClient(resilience.client(builder, properties.timeout(), OutboundDestination.COURSES),
                properties, tokenProvider);
    }
}

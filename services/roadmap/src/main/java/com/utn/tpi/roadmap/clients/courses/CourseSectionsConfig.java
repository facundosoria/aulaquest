package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Publica el cliente de secciones de Courses (recorrido del roadmap). */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class CourseSectionsConfig {

    /**
     * Arma el cliente HTTP, con el timeout configurado.
     * @param builder constructor de {@link RestClient} de Spring
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico propio de Roadmap
     * @param rejectionMonitor monitor de rechazos de token
     * @return el cliente de secciones
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-sections", name = "mode", havingValue = "http",
            matchIfMissing = true)
    public CourseSectionsClient httpCourseSectionsClient(RestClient.Builder builder, OutboundResilience resilience,
                                                         CourseSectionsProperties properties,
                                                         TechnicalTokenProvider tokenProvider,
                                                         CourseTokenRejectionMonitor rejectionMonitor) {
        return new HttpCourseSectionsClient(
                resilience.client(builder, properties.timeout(), OutboundDestination.COURSES),
                properties, tokenProvider, rejectionMonitor);
    }
}

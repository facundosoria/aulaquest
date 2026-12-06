package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Publica el cliente de parámetros efectivos de Courses. */
@Configuration(proxyBeanMethods = false)
public class CourseParametersConfig {

    /**
     * Arma el cliente HTTP con el timeout configurado.
     * @param builder constructor de {@link RestClient}
     * @param resilience breaker y reintento del destino
     * @param properties configuración externa
     * @param tokenProvider token técnico de Roadmap
     * @return el cliente de parámetros
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-parameters", name = "mode", havingValue = "http",
            matchIfMissing = true)
    public CourseParametersClient httpCourseParametersClient(RestClient.Builder builder, OutboundResilience resilience,
                                                             CourseParametersProperties properties,
                                                             TechnicalTokenProvider tokenProvider) {
        return new HttpCourseParametersClient(resilience.client(builder, properties.timeout(), OutboundDestination.COURSES),
                properties, tokenProvider);
    }
}

package com.utn.tpi.roadmap.clients;

import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registra la propagación de correlación en todos los clientes HTTP
 * salientes construidos con el {@code RestClient.Builder} autoconfigurado
 * por Spring Boot. Así cada llamada a otro microservicio conserva
 * {@code traceparent} y {@code X-Request-Id} de la request entrante sin
 * que cada configuración lo repita.
 */
@Configuration(proxyBeanMethods = false)
public class CorrelationPropagationConfig {

    /**
     * Agrega el interceptor que copia la correlación de la request entrante.
     * @return customizer compartido por los clientes salientes
     */
    @Bean
    public RestClientCustomizer correlationPropagationCustomizer() {
        return builder -> builder.requestInterceptor(CorrelationPropagationInterceptor.propagate());
    }
}

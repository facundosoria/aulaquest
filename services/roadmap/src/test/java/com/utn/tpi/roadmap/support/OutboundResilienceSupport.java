package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilienceProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Protección real para los contextos mínimos que prueban una sola configuración de cliente. */
@Configuration(proxyBeanMethods = false)
public class OutboundResilienceSupport {

    /** @return protección con los valores por defecto del servicio */
    @Bean
    OutboundResilience outboundResilience() {
        return new OutboundResilience(new OutboundResilienceProperties(20, 10, 50, Duration.ofSeconds(30), 3,
                Duration.ofMillis(100)), new SimpleMeterRegistry());
    }
}

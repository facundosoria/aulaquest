package com.utn.tpi.roadmap.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Reloj de la aplicación, inyectable para fijarlo en tests.
 */
@Configuration
public class ClockConfig {

    /**
     * Reloj UTC del sistema.
     * @return reloj del sistema
     */
    @Bean
    public Clock applicationClock() {
        return Clock.systemUTC();
    }
}

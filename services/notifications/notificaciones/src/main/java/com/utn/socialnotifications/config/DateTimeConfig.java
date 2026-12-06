package com.utn.socialnotifications.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for date and time related beans.
 */
@Configuration
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class DateTimeConfig {

    /**
     * Provides the system default UTC clock bean for injection.
     *
     * @return system UTC clock.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}

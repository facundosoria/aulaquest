package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Exposes the UTC system clock so services can be tested with a fixed one.
 */
@Configuration
public class ClockConfig {

    /**
     * UTC system clock.
     * @return the clock used to timestamp domain changes
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}

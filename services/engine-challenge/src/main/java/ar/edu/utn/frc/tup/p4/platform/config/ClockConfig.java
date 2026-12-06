package ar.edu.utn.frc.tup.p4.platform.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the application-wide clock so time-dependent services can be
 * tested against a fixed, deterministic time source.
 */
@Configuration
public class ClockConfig {

    /**
     * Application clock, aligned with {@code LocalDateTime.now()} usage.
     *
     * @return the shared clock instance
     */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}

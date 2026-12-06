package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Time source configuration for business rules that depend on the current
 * instant.
 */
@Configuration
public class ClockConfig {

    /**
     * Provides the application clock. Tests can replace it with a fixed clock.
     *
     * <p>Keep it in the system default zone: {@code OrderEntity} writes
     * {@code updatedAt} with {@code LocalDateTime.now()} (JVM zone), and the
     * hold reconciliation compares {@code updatedAt} against a cutoff built in
     * this clock's zone. A clock in another zone would shift that legacy
     * cutoff silently (US-5219 T02).</p>
     *
     * @return system clock in the default application time zone
     */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}

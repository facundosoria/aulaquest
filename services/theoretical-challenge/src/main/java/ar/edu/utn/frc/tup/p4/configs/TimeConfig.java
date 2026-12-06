package ar.edu.utn.frc.tup.p4.configs;

import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** CI-76 y H-23: reloj UTC inyectable. */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {
    /** La precision de TIMESTAMPTZ en PostgreSQL. */
    private static final Duration MICROSECOND = Duration.ofNanos(1_000);

    /**
     * Reloj real que avanza de a microsegundos; los tests pueden reemplazarlo sin
     * tolerancia artificial.
     *
     * <p>En Windows {@code Clock.systemUTC()} da nanosegundos y la base guarda
     * microsegundos: un instante tomado del reloj y el mismo instante leido de la base
     * no coincidian (el plazo del intento podia quedar 1 us despues, y la primera
     * respuesta de una entrega mostraba otro {@code submittedAt} que las siguientes).</p>
     *
     * @return reloj UTC con precision de microsegundos
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemUTC(), MICROSECOND);
    }
}

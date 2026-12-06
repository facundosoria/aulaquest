package com.utn.tpi.roadmap.graph.resilience;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.exceptions.ServiceUnavailableException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Circuito de Neo4j: abre tras fallos de disponibilidad, bloquea mientras está
 * abierto, prueba una vez en half-open y no cuenta errores de datos.
 */
@DisplayName("GraphAvailability")
class GraphAvailabilityTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    private GraphAvailability availability;

    @BeforeEach
    void setUp() {
        availability = new GraphAvailability(
                new GraphResilienceProperties(2, Duration.ofSeconds(30), 1, Duration.ofSeconds(1)),
                clock, new SimpleMeterRegistry());
    }

    @Test
    void startsClosedAndAllowsRequests() {
        assertThat(availability.isAvailable()).isTrue();
        assertThat(availability.allowRequest()).isTrue();
        assertThat(availability.state()).isEqualTo("CLOSED");
    }

    @Test
    void opensAfterTheConfiguredAvailabilityFailures() {
        availability.recordFailure(new ServiceUnavailableException("down"));
        assertThat(availability.isAvailable()).isTrue();

        availability.recordFailure(new ServiceUnavailableException("down"));

        assertThat(availability.state()).isEqualTo("OPEN");
        assertThat(availability.isAvailable()).isFalse();
        assertThat(availability.allowRequest()).isFalse();
    }

    @Test
    void afterTheOpenWindowIsAvailableAndAllowsOneProbe() {
        openCircuit();
        now.set(now.get().plusSeconds(31));

        assertThat(availability.isAvailable()).isTrue();
        assertThat(availability.isOpen()).isTrue();
        assertThat(availability.allowRequest()).isTrue();
        assertThat(availability.state()).isEqualTo("HALF_OPEN");
        assertThat(availability.allowRequest()).isFalse();

        availability.recordSuccess();

        assertThat(availability.state()).isEqualTo("CLOSED");
        assertThat(availability.allowRequest()).isTrue();
    }

    @Test
    void aFailedProbeReopensTheCircuit() {
        openCircuit();
        now.set(now.get().plusSeconds(31));
        assertThat(availability.allowRequest()).isTrue();

        availability.recordFailure(new ServiceUnavailableException("still down"));

        assertThat(availability.state()).isEqualTo("OPEN");
        assertThat(availability.allowRequest()).isFalse();
    }

    @Test
    void dataErrorsDoNotOpenTheCircuit() {
        for (int attempt = 0; attempt < 10; attempt++) {
            availability.recordFailure(new IllegalStateException("bad roadmap data"));
        }

        assertThat(availability.state()).isEqualTo("CLOSED");
        assertThat(availability.isAvailable()).isTrue();
    }

    private void openCircuit() {
        availability.recordFailure(new ServiceUnavailableException("down"));
        availability.recordFailure(new ServiceUnavailableException("down"));
        assertThat(availability.state()).isEqualTo("OPEN");
    }
}

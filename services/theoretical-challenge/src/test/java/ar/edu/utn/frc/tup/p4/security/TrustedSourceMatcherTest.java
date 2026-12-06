package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** SEC-01 - Las direcciones del gateway: IPs, rangos y nombres resueltos. */
class TrustedSourceMatcherTest {

    /** El intervalo de resolucion de los tests. */
    private static final Duration REFRESH = Duration.ofMinutes(1);

    /** Un instante fijo. */
    private static final Instant NOW = Instant.parse("2026-11-16T12:00:00Z");

    /** Un nombre de gateway de mentira. */
    private static final String GATEWAY = "gateway.tailnet.example";

    /** Un reloj que el test mueve. */
    private static final class MovingClock extends Clock {
        /** El instante actual. */
        private final AtomicReference<Instant> now = new AtomicReference<>(NOW);

        void advance(final Duration amount) {
            now.set(now.get().plus(amount));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    private static TrustedSourceMatcher literals(final String... sources) {
        return new TrustedSourceMatcher(List.of(sources), hostname -> {
            throw new UnknownHostException(hostname);
        }, Clock.fixed(NOW, ZoneOffset.UTC), REFRESH);
    }

    @Test
    @DisplayName("SEC-01: una IP, un rango IPv4 y uno IPv6 coinciden solo con lo suyo")
    void literalAddressesAndRanges() {
        final TrustedSourceMatcher matcher = literals("10.0.0.5", "100.64.0.0/10", "fd00::/8");
        assertThat(matcher.matches("10.0.0.5")).isTrue();
        assertThat(matcher.matches("192.0.2.22")).isTrue();
        assertThat(matcher.matches("fd00::1")).isTrue();
        assertThat(matcher.matches("10.0.0.6")).isFalse();
        assertThat(matcher.matches("100.128.0.1")).isFalse();
        assertThat(matcher.matches("::1")).isFalse();
    }

    @Test
    @DisplayName("SEC-01: sin origen o con algo que no es una IP no coincide nada")
    void blankOrMalformedNeverMatches() {
        final TrustedSourceMatcher matcher = literals("0.0.0.0/0");
        assertThat(matcher.matches(null)).isFalse();
        assertThat(matcher.matches(" ")).isFalse();
        assertThat(matcher.matches("gateway.example")).isFalse();
    }

    @Test
    @DisplayName("SEC-01: un nombre de host se resuelve y se vuelve a resolver pasado el refresh")
    void hostnamesAreResolvedAndRefreshed() {
        final MovingClock clock = new MovingClock();
        final AtomicReference<String> address = new AtomicReference<>("192.0.2.16");
        final AtomicInteger lookups = new AtomicInteger();
        final TrustedSourceMatcher matcher = new TrustedSourceMatcher(List.of(GATEWAY), hostname -> {
            lookups.incrementAndGet();
            return List.of(InetAddress.getByName(address.get()));
        }, clock, REFRESH);

        assertThat(matcher.matches("192.0.2.16")).isTrue();
        address.set("192.0.2.23");
        assertThat(matcher.matches("192.0.2.23")).as("dentro del refresh usa la resolucion guardada").isFalse();
        assertThat(lookups).hasValue(1);

        clock.advance(REFRESH);
        assertThat(matcher.matches("192.0.2.23")).isTrue();
        assertThat(matcher.matches("192.0.2.16")).isFalse();
        assertThat(lookups).hasValue(2);
    }

    @Test
    @DisplayName("SEC-01: sin ninguna resolucion buena un nombre no coincide con nada")
    void unresolvableNameNeverOpens() {
        final TrustedSourceMatcher matcher = new TrustedSourceMatcher(List.of(GATEWAY), hostname -> {
            throw new UnknownHostException(hostname);
        }, Clock.fixed(NOW, ZoneOffset.UTC), REFRESH);
        assertThat(matcher.matches("10.1.1.1")).isFalse();
    }

    @Test
    @DisplayName("SEC-01: si el DNS falla despues, se conserva la resolucion anterior y se reintenta al refresh")
    void failedResolutionKeepsPrevious() throws UnknownHostException {
        final MovingClock clock = new MovingClock();
        final InetAddress gateway = InetAddress.getByName("10.1.1.1");
        final AtomicInteger lookups = new AtomicInteger();
        final TrustedSourceMatcher matcher = new TrustedSourceMatcher(List.of(GATEWAY), hostname -> {
            if (lookups.incrementAndGet() > 1) {
                throw new UnknownHostException(hostname);
            }
            return List.of(gateway);
        }, clock, REFRESH);

        assertThat(matcher.matches("10.1.1.1")).isTrue();
        clock.advance(REFRESH);
        assertThat(matcher.matches("10.1.1.1")).isTrue();
        assertThat(matcher.matches("10.1.1.1")).isTrue();
        assertThat(lookups).as("un DNS caido no se consulta en cada pedido").hasValue(2);
    }
}

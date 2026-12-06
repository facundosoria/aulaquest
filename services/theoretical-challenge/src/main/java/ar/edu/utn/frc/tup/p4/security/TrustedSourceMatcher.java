package ar.edu.utn.frc.tup.p4.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SEC-01 - Dice si una IP es la del gateway.
 *
 * <p>Una entrada es una IP, un rango CIDR o un nombre de host. Los nombres se resuelven cada {@code refresh}:
 * en la malla de Tailscale el gateway se nombra por su FQDN y nunca por IP ({@code micro-on-the-tailscale-mesh}),
 * y su IP puede cambiar sin que cambie el nombre. Si una resolucion falla se conserva la anterior; sin ninguna
 * resolucion buena, el nombre no coincide con nada. Nunca se abre por no poder resolver.</p>
 */
@Slf4j
public final class TrustedSourceMatcher {

    /** Las IPs y rangos literales, que no cambian. */
    private final List<IpAddressMatcher> literals = new ArrayList<>();

    /** Los nombres de host, que se resuelven. */
    private final List<String> hostnames = new ArrayList<>();

    /** Quien resuelve un nombre: el DNS en produccion, uno fijo en los tests. */
    private final Resolver resolver;

    /** El reloj de la aplicacion. */
    private final Clock clock;

    /** Cada cuanto se resuelve otra vez. */
    private final Duration refresh;

    /** La ultima resolucion de los nombres. */
    private volatile Resolution resolution = new Resolution(Instant.MIN, List.of());

    /**
     * Resuelve un nombre de host a sus direcciones.
     */
    @FunctionalInterface
    public interface Resolver {
        /**
         * Las direcciones de un nombre.
         *
         * @param hostname el nombre
         * @return sus direcciones
         * @throws UnknownHostException si no se puede resolver
         */
        List<InetAddress> resolve(String hostname) throws UnknownHostException;
    }

    /**
     * Una resolucion y cuando se hizo.
     *
     * @param at cuando se resolvio
     * @param matchers las direcciones que devolvio
     */
    private record Resolution(Instant at, List<IpAddressMatcher> matchers) {
    }

    /**
     * Arma el matcher con el DNS del sistema.
     *
     * @param sources       IPs, rangos CIDR o nombres de host
     * @param appClock      el reloj de la aplicacion
     * @param refreshPeriod cada cuanto se resuelve un nombre
     * @return el matcher
     */
    public static TrustedSourceMatcher of(final List<String> sources, final Clock appClock,
                                          final Duration refreshPeriod) {
        return new TrustedSourceMatcher(sources, hostname -> Arrays.asList(InetAddress.getAllByName(hostname)),
                appClock, refreshPeriod);
    }

    /**
     * Arma el matcher.
     *
     * @param sources       IPs, rangos CIDR o nombres de host
     * @param dns           quien resuelve los nombres
     * @param appClock      el reloj de la aplicacion
     * @param refreshPeriod cada cuanto se resuelve un nombre
     */
    public TrustedSourceMatcher(final List<String> sources, final Resolver dns, final Clock appClock,
                                final Duration refreshPeriod) {
        this.resolver = dns;
        this.clock = appClock;
        this.refresh = refreshPeriod;
        for (final String source : sources) {
            try {
                literals.add(new IpAddressMatcher(source));
            } catch (IllegalArgumentException hostname) {
                // IpAddressMatcher rechaza los nombres de host a proposito: esos se resuelven aca.
                hostnames.add(source);
            }
        }
    }

    /**
     * Si la direccion es una de las de confianza.
     *
     * @param address la IP del otro extremo de la conexion TCP
     * @return {@code true} si coincide con alguna entrada
     */
    public boolean matches(final String address) {
        if (address == null || address.isBlank()) {
            return false;
        }
        try {
            return literals.stream().anyMatch(matcher -> matcher.matches(address))
                    || resolved().stream().anyMatch(matcher -> matcher.matches(address));
        } catch (IllegalArgumentException notAnAddress) {
            return false;
        }
    }

    private List<IpAddressMatcher> resolved() {
        if (hostnames.isEmpty()) {
            return List.of();
        }
        final Instant now = clock.instant();
        final Resolution current = resolution;
        if (current.at() != Instant.MIN && current.at().plus(refresh).isAfter(now)) {
            return current.matchers();
        }
        try {
            final List<IpAddressMatcher> fresh = resolveAll();
            resolution = new Resolution(now, fresh);
            return fresh;
        } catch (UnknownHostException failed) {
            log.warn("[SEC-01] No se pudo resolver el gateway ({}); se conserva la resolucion anterior", failed.getMessage());
            // Se reintenta en el proximo refresh y no en cada pedido: un DNS caido no se multiplica por la carga.
            resolution = new Resolution(now, current.matchers());
            return current.matchers();
        }
    }

    private List<IpAddressMatcher> resolveAll() throws UnknownHostException {
        final List<IpAddressMatcher> fresh = new ArrayList<>();
        for (final String hostname : hostnames) {
            resolver.resolve(hostname).forEach(address -> fresh.add(new IpAddressMatcher(address.getHostAddress())));
        }
        return List.copyOf(fresh);
    }
}

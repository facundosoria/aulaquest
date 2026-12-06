package ar.edu.utn.frc.tup.p4.security;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * SEC-01 - Corta en el micro el pedido que no viene del gateway.
 *
 * <p>{@link GatewayIdentityFilter} cree en los headers de identidad porque el gateway borra los que manda el
 * cliente (CI-77). Quien llega directo al puerto de trafico se salta ese borrado y puede afirmar ser el motor o un
 * ADMIN. Este filtro mira la IP del otro extremo de la conexion TCP y, si no es la del gateway, no deja que el
 * pedido llegue a la cadena de seguridad.</p>
 *
 * <p>Tiene que correr <strong>antes</strong> de {@code ForwardedHeaderFilter}: despues, {@code getRemoteAddr()}
 * devuelve lo que diga {@code X-Forwarded-For}, que tambien lo escribe el cliente. Por eso Boot no registra ese
 * filtro ({@code server.forward-headers-strategy=none}) y lo registra {@code FiltersConfig} detras de este.</p>
 *
 * <p>Actuator queda afuera: vive en el puerto de management, que raspan Prometheus y Eureka desde otras IPs, y en
 * el puerto de trafico no expone nada (HealthEndpointTest).</p>
 */
@Slf4j
public final class TrustedGatewayFilter extends OncePerRequestFilter {

    /** El prefijo de Actuator, que no pasa por el gateway. */
    private static final String ACTUATOR = "/actuator";

    /** El modo. */
    private final TrustedGatewayMode mode;

    /** Las direcciones del gateway. */
    private final TrustedSourceMatcher gateway;

    /** Quien contesta el 403 con el ErrorApi del resto del API. */
    private final AccessDeniedResponse denied;

    /** La metrica de rechazos, la misma de los demas accesos denegados. */
    private final MeterRegistry meterRegistry;

    /**
     * Arma el filtro.
     *
     * @param filterMode   el modo
     * @param trusted      las direcciones del gateway
     * @param deniedWriter quien escribe el 403
     * @param registry     el registro de metricas
     */
    public TrustedGatewayFilter(final TrustedGatewayMode filterMode, final TrustedSourceMatcher trusted,
                                final AccessDeniedResponse deniedWriter, final MeterRegistry registry) {
        this.mode = filterMode;
        this.gateway = trusted;
        this.denied = deniedWriter;
        this.meterRegistry = registry;
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        return mode == TrustedGatewayMode.OFF || request.getRequestURI().startsWith(ACTUATOR);
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        final String peer = request.getRemoteAddr();
        if (gateway.matches(peer)) {
            filterChain.doFilter(request, response);
            return;
        }
        meterRegistry.counter("teoricos.access.denied", "reason", "untrusted_source").increment();
        log.warn("[SEC-01] Pedido que no viene del gateway | origen={} metodo={} ruta={} modo={}",
                peer, request.getMethod(), request.getRequestURI(), mode);
        if (mode == TrustedGatewayMode.ENFORCE) {
            denied.untrustedSource(response);
            return;
        }
        filterChain.doFilter(request, response);
    }
}

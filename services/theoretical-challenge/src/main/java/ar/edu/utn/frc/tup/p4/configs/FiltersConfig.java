package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.AccessDeniedResponse;
import ar.edu.utn.frc.tup.p4.security.RequestLogFilter;
import ar.edu.utn.frc.tup.p4.security.TrustedGatewayFilter;
import ar.edu.utn.frc.tup.p4.security.TrustedSourceMatcher;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ForwardedHeaderFilter;

import java.time.Clock;

/**
 * Registra los filtros que corren por fuera de la cadena de seguridad.
 *
 * <p>Se usa {@link FilterRegistrationBean} y no {@code @Component} para poder
 * fijar el orden a mano: el log tiene que envolver todo, incluida la cadena de
 * seguridad, porque si no un 401 se va sin quedar registrado en ningun lado.</p>
 *
 * <p>Envuelve todo menos una cosa: el filtro de observacion de Spring Boot
 * ({@code ServerHttpObservationFilter}, en {@code HIGHEST_PRECEDENCE + 1}), que
 * es el que abre el span de la request y pone {@code traceId}/{@code spanId} en
 * el MDC. Si el log corriera por fuera, su linea se escribiria con el span ya
 * cerrado y sin traza.</p>
 *
 * <p>SEC-01: adentro del log va el filtro de origen y recien despues el de {@code X-Forwarded-*}. El orden es la
 * defensa: el de origen tiene que ver la IP real de la conexion, y el de forwarded la reemplaza por la del header.
 * El rechazo queda igual en el log, que corre antes.</p>
 */
@Configuration(proxyBeanMethods = false)
public final class FiltersConfig {

    /** Orden del filtro de observacion de Spring Boot, que abre el span. */
    private static final int OBSERVATION_FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 1;

    /** El log, inmediatamente adentro de la observacion. */
    private static final int REQUEST_LOG_ORDER = OBSERVATION_FILTER_ORDER + 1;

    /** SEC-01: el origen, con la IP de la conexion todavia intacta. */
    private static final int TRUSTED_GATEWAY_ORDER = REQUEST_LOG_ORDER + 1;

    /** SEC-01: recien ahora se cree en {@code X-Forwarded-*}. */
    private static final int FORWARDED_HEADER_ORDER = TRUSTED_GATEWAY_ORDER + 1;

    /** Todas las rutas. */
    private static final String ALL = "/*";

    /**
     * Registra el filtro de log inmediatamente adentro del de observacion.
     *
     * @return el registro del filtro
     */
    @Bean
    public FilterRegistrationBean<RequestLogFilter> requestLogFilter() {
        final FilterRegistrationBean<RequestLogFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new RequestLogFilter());
        registration.addUrlPatterns(ALL);
        registration.setOrder(REQUEST_LOG_ORDER);
        return registration;
    }

    /**
     * SEC-01: corta lo que no viene del gateway, antes de que se lea un header de identidad.
     *
     * @param settings las direcciones y el modo
     * @param denied   quien escribe el 403
     * @param registry el registro de metricas
     * @param clock    el reloj de la aplicacion
     * @return el registro del filtro
     */
    @Bean
    public FilterRegistrationBean<TrustedGatewayFilter> trustedGatewayFilter(final TrustedGatewaySettings settings,
                                                                             final AccessDeniedResponse denied,
                                                                             final MeterRegistry registry,
                                                                             final Clock clock) {
        final TrustedSourceMatcher gateway = TrustedSourceMatcher.of(settings.trustedSources(), clock,
                settings.refresh());
        final FilterRegistrationBean<TrustedGatewayFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new TrustedGatewayFilter(settings.mode(), gateway, denied, registry));
        registration.addUrlPatterns(ALL);
        registration.setOrder(TRUSTED_GATEWAY_ORDER);
        return registration;
    }

    /**
     * SEC-01: el {@code ForwardedHeaderFilter} que antes registraba Boot con {@code framework}, ahora detras del
     * filtro de origen. Sigue haciendo lo mismo: que el {@code Location} de un 201 apunte al gateway.
     *
     * @return el registro del filtro
     */
    @Bean
    public FilterRegistrationBean<ForwardedHeaderFilter> forwardedHeaderFilter() {
        final FilterRegistrationBean<ForwardedHeaderFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new ForwardedHeaderFilter());
        registration.addUrlPatterns(ALL);
        registration.setOrder(FORWARDED_HEADER_ORDER);
        return registration;
    }
}

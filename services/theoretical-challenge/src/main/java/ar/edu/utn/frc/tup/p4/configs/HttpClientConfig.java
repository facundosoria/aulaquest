package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.RequestLogFilter;
import org.slf4j.MDC;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configura las llamadas que salen del microservicio.
 *
 * <p><strong>No se declara un RestClient con baseUrl compartida, a proposito.</strong>
 * Todas nuestras llamadas salen hacia el gateway, pero cada grupo al que le
 * hablamos es un destino distinto y su direccion sale de su propia property
 * ({@code G02Port}, {@code LlmCorrectionPort}). Un cliente unico con la baseUrl adentro
 * invita a que los paths queden escritos en cualquier lado, y el dia que uno de
 * los otros grupos cambie algo no se puede mover uno sin mover el resto.</p>
 *
 * <p>Lo que si es comun a todas las llamadas es la correlacion: el
 * {@code X-Request-Id} que recibimos tiene que seguir viaje, o la cadena se
 * corta justo donde empieza a ser dificil de seguir. Eso va aca, en un
 * {@link RestClientCustomizer}, que Spring aplica al {@code RestClient.Builder}
 * que inyecte cualquiera.</p>
 *
 * <p>El {@code traceparent} no se toca aca: lo escribe la instrumentacion de
 * Micrometer del mismo builder autoconfigurado, con un span hijo del que abrio
 * la request. Por eso las llamadas salientes se hacen siempre con el builder
 * inyectado; uno armado a mano con {@code RestClient.builder()} no propaga nada.</p>
 *
 * <p><strong>Deuda conocida: el MDC es thread-local.</strong> Esto funciona
 * mientras la llamada saliente se haga en el mismo hilo que atendio la request.
 * Si algun dia sale desde un {@code @Async}, un {@code CompletableFuture} o un
 * pool, el interceptor corre sin el MDC de la request y la llamada viaja sin
 * {@code X-Request-Id}, en silencio. La solucion entonces no es parchear aca
 * sino propagar el contexto al hilo (un {@code TaskDecorator}).</p>
 */
@Configuration(proxyBeanMethods = false)
public final class HttpClientConfig {

    /**
     * Hace que toda llamada saliente lleve la correlacion de la que entro.
     *
     * @return el customizer que Spring aplica a los RestClient.Builder
     */
    @Bean
    public RestClientCustomizer correlationPropagation() {
        return builder -> builder.requestInterceptor((request, body, execution) -> {
            copyFromMdc(RequestLogFilter.MDC_REQUEST_ID, IdentityHeaders.REQUEST_ID, request.getHeaders()::add,
                    request.getHeaders()::containsHeader);
            return execution.execute(request, body);
        });
    }

    private static void copyFromMdc(final String mdcKey,
                                     final String header,
                                     final java.util.function.BiConsumer<String, String> add,
                                     final java.util.function.Predicate<String> alreadyPresent) {
        // Si quien arma la llamada puso el header a mano, gana el: puede tener
        // una razon que nosotros no conocemos.
        if (alreadyPresent.test(header)) {
            return;
        }
        final String value = MDC.get(mdcKey);
        if (value != null && !value.isBlank()) {
            add.accept(header, value);
        }
    }
}

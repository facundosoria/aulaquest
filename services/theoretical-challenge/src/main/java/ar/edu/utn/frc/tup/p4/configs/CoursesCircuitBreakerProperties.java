package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cuando se deja de llamar al Tema 02 (Cursos) porque viene fallando (HU23).
 *
 * <p>Los valores por defecto son los del contrato {@code micro-to-micro-calls-with-a-service-token} de
 * SkillHub: el breaker se abre con el 50 % de fallos sobre las ultimas 20 llamadas. Abierto, se
 * contesta 503 sin llamar a Cursos durante el {@code Retry-After} de {@link CoursesClientProperties}:
 * no tiene sentido seguir sumandole pedidos a un servicio caido, ni hacer esperar al alumno por una
 * respuesta que no va a llegar.</p>
 *
 * @param failureRateThreshold porcentaje de fallos, de 1 a 100, a partir del cual se abre
 * @param slidingWindowSize    cuantas llamadas recientes se miran para calcular ese porcentaje
 */
@ConfigurationProperties(prefix = "app.clients.courses.circuit-breaker")
public record CoursesCircuitBreakerProperties(int failureRateThreshold, int slidingWindowSize) {

    /** Un porcentaje no puede pasar de cien. */
    private static final int MAX_PERCENT = 100;

    /**
     * Valida la configuracion.
     *
     * @param failureRateThreshold porcentaje de fallos para abrir
     * @param slidingWindowSize    llamadas que se miran
     * @throws IllegalArgumentException si el porcentaje no esta entre 1 y 100 o la ventana no es positiva
     */
    public CoursesCircuitBreakerProperties {
        if (failureRateThreshold <= 0 || failureRateThreshold > MAX_PERCENT) {
            throw new IllegalArgumentException("app.clients.courses.circuit-breaker.failure-rate-threshold "
                    + "tiene que estar entre 1 y " + MAX_PERCENT);
        }
        if (slidingWindowSize <= 0) {
            throw new IllegalArgumentException("app.clients.courses.circuit-breaker.sliding-window-size "
                    + "tiene que ser positivo");
        }
    }
}

package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * HU91 (#8455): como se le pide al Tema 07 ({@code llm-service}) la sugerencia de correccion de una
 * respuesta abierta, a traves del gateway.
 *
 * <p>El path, la audiencia y el scope son del contrato del Tema 07 ({@code llm-service.openapi.yaml}
 * 3.14.0, {@code POST /v1/courses/{courseCohortId}/open-answer-corrections}), por eso se configuran y no
 * se escriben en el codigo. Se validan al arrancar: un valor invalido frena el servicio nombrando la
 * propiedad.</p>
 *
 * <p>El pedido sale fuera del camino del alumno. El gateway corta cada request en 25 s en produccion
 * ({@code GATEWAY_TIMEOUT=25s} en {@code config/api-gateway.env} de {@code tpi-system-compose}); el camino con
 * IA del Tema 07 puede tardar hasta 15 s, asi que el {@code read-timeout} se le deja en 20 s. Esperar mas que
 * el corte del gateway no sirve, porque ya habria respondido 503.</p>
 *
 * @param gatewayUrl     direccion del gateway; las llamadas salen por ahi, nunca al host del Tema 07
 * @param connectTimeout cuanto se espera para abrir la conexion
 * @param readTimeout    cuanto se espera la respuesta una vez conectado
 * @param openAnswerPath el path del corrector detras del gateway, con {@value #COHORT_VARIABLE}
 * @param audience       el servicio destino del token
 * @param scope          la operacion del token
 */
@ConfigurationProperties(prefix = "app.clients.llm")
public record LlmClientProperties(URI gatewayUrl, Duration connectTimeout, Duration readTimeout,
                                  String openAnswerPath, String audience, String scope) {

    /** La variable del path que se reemplaza por la cohorte del pedido de generacion. */
    public static final String COHORT_VARIABLE = "{courseCohortId}";

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.llm.";

    /**
     * El corte del time limiter del gateway en produccion: {@code GATEWAY_TIMEOUT=25s} en
     * {@code config/api-gateway.env} de {@code tpi-system-compose} (la fuente de verdad). El default del
     * codigo del gateway es 3 s, pero el despliegue lo sube a 25 s desde el 2026-09-28; el contrato de SkillHub
     * {@code api-gateway-contract-for-services-behind-it} (v3) todavia dice 3 s y quedo desactualizado. El
     * acuerdo con el Tema 07 ({@code tema-04-corrector-preguntas-abiertas-propuesta.md} seccion 4.4) fija el
     * camino con IA en {@code LLM_OPEN_ANSWER_AI_DEADLINE=15s}, "menor que 25 s". A diferencia de Cursos (que
     * se mantiene muy por debajo porque esta en el camino del alumno), este pedido sale fuera de ese camino.
     */
    private static final Duration GATEWAY_TIMEOUT = Duration.ofSeconds(25);

    /**
     * Valida la configuracion.
     *
     * @param gatewayUrl     direccion del gateway
     * @param connectTimeout tiempo limite para conectar
     * @param readTimeout    tiempo limite para leer la respuesta
     * @param openAnswerPath el path del corrector
     * @param audience       la audiencia del token
     * @param scope          el scope del token
     * @throws IllegalArgumentException si falta un valor, un tiempo no es positivo o no entra en el corte del gateway
     */
    public LlmClientProperties {
        CoursesClientProperties.requireHttpUrl(gatewayUrl, PREFIX + "gateway-url");
        CoursesClientProperties.requirePositive(connectTimeout, PREFIX + "connect-timeout");
        CoursesClientProperties.requirePositive(readTimeout, PREFIX + "read-timeout");
        if (connectTimeout.plus(readTimeout).compareTo(GATEWAY_TIMEOUT) >= 0) {
            throw new IllegalArgumentException(PREFIX + "connect-timeout + " + PREFIX + "read-timeout tiene que "
                    + "quedar por debajo de " + GATEWAY_TIMEOUT.toSeconds()
                    + " s, el corte del gateway");
        }
        if (openAnswerPath == null || !openAnswerPath.startsWith("/") || !openAnswerPath.contains(COHORT_VARIABLE)) {
            throw new IllegalArgumentException(PREFIX + "open-answer-path tiene que empezar con / y contener "
                    + COHORT_VARIABLE);
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "audience es obligatorio");
        }
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "scope es obligatorio");
        }
    }

    /**
     * El token que hace falta para pedir la sugerencia.
     *
     * @return la audiencia y el scope
     */
    public ServiceTokenGrant grant() {
        return new ServiceTokenGrant(audience, scope);
    }
}

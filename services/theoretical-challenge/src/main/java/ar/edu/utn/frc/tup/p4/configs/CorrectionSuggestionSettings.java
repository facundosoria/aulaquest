package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * HU91 (#10479): como se piden las sugerencias del Tema 07 para las respuestas abiertas de la cola.
 *
 * <p>El cierre de la entrega solo deja cada respuesta en {@code REQUESTED}; el pedido lo hace un barrido,
 * fuera del camino del alumno. Los valores se validan al arrancar: uno invalido frena el servicio
 * nombrando la property.</p>
 *
 * @param sweepBatchSize cuantas respuestas pide el barrido como maximo por vuelta
 * @param giveUpAfter    cuanto se sigue reintentando una respuesta, desde el primer pedido, antes de dejarla
 *                       sin sugerencia: un 409 que no se resuelve o una falla al pedir o al guardar
 * @param retryDelay     cuanto espera el barrido para reintentar una respuesta que ya intento
 * @param maxReanalyses  re-analisis: cuantos puede pedir el profesor por respuesta; el re-analisis reusa
 *                       {@code retry-delay} y {@code give-up-after}, contados desde su propio pedido
 */
@ConfigurationProperties(prefix = "app.correction.suggestion")
public record CorrectionSuggestionSettings(int sweepBatchSize, Duration giveUpAfter, Duration retryDelay,
                                           @DefaultValue("3") int maxReanalyses) {

    /**
     * Valida el lote y la espera.
     *
     * @param sweepBatchSize tope del barrido por vuelta
     * @param giveUpAfter    cuanto se reintenta una respuesta
     * @param retryDelay     cuanto se espera entre reintentos
     * @param maxReanalyses  el tope de re-analisis por respuesta
     * @throws IllegalArgumentException si alguno no es positivo
     */
    public CorrectionSuggestionSettings {
        if (sweepBatchSize <= 0) {
            throw new IllegalArgumentException("app.correction.suggestion.sweep-batch-size tiene que ser positivo");
        }
        if (giveUpAfter == null || giveUpAfter.isNegative() || giveUpAfter.isZero()) {
            throw new IllegalArgumentException("app.correction.suggestion.give-up-after tiene que ser positivo");
        }
        if (retryDelay == null || retryDelay.isNegative() || retryDelay.isZero()) {
            throw new IllegalArgumentException("app.correction.suggestion.retry-delay tiene que ser positivo");
        }
        if (maxReanalyses <= 0) {
            throw new IllegalArgumentException("app.correction.suggestion.max-reanalyses tiene que ser positivo");
        }
    }
}

package ar.edu.utn.frc.tup.p4.models;

/**
 * Re-analisis de la sugerencia - En que punto esta el ultimo re-analisis que pidio el profesor para una respuesta
 * abierta de la cola.
 *
 * <p>Es un estado aparte de {@link SuggestionStatus} a proposito: la sugerencia anterior se sigue mostrando mientras
 * se re-analiza, y {@code REQUESTED} de la sugerencia significa otra cosa para el respaldo lexico y el cierre de la
 * HU96. Los valores son los de la tabla de referencia {@code teoricos.reanalysis_statuses}: sumar uno aca obliga a
 * sumarlo con un {@code INSERT} en una migracion nueva. Una respuesta a la que nunca se le pidio re-analisis no tiene
 * estado.</p>
 */
public enum ReanalysisStatus {

    /** Se pidio y el barrido todavia no trajo un resultado valido. */
    REQUESTED,

    /** La sugerencia actual salio del ultimo re-analisis. */
    COMPLETED,

    /** El ultimo re-analisis fallo: se conserva la sugerencia anterior. */
    FAILED,

    /**
     * Avisos de IA - El Tema 07 no aplico IA al ultimo re-analisis ({@code ai_outcome NOT_APPLIED}: curso sin IA,
     * camino apagado o respuesta sospechosa). No es una falla: se conserva la sugerencia anterior y el pedido no
     * descuenta del tope.
     */
    NOT_APPLIED
}

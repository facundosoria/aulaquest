package ar.edu.utn.frc.tup.p4.models;

/**
 * HU91 - En que punto esta la sugerencia del Tema 07 para una respuesta abierta de la cola.
 *
 * <p>Los valores son los de la tabla de referencia {@code teoricos.suggestion_statuses}: sumar uno
 * aca obliga a sumarlo con un {@code INSERT} en una migracion nueva. Una respuesta encolada antes
 * de HU91 no tiene estado.</p>
 */
public enum SuggestionStatus {

    /** Se pidio y no hay respuesta todavia: el barrido la vuelve a pedir con la misma clave. */
    REQUESTED,

    /** El Tema 07 respondio y la sugerencia esta guardada. */
    SUGGESTED,

    /** El Tema 07 fallo: la respuesta queda en la cola manual, sin sugerencia (HU91-CA3). */
    UNAVAILABLE,

    /** La pregunta no viene del generador: no se le pide nada al Tema 07 (D3 de HU91). */
    NO_ORIGIN
}

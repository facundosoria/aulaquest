package ar.edu.utn.frc.tup.p4.models;

/**
 * Re-analisis de la sugerencia - Por que hoy no se puede pedir un re-analisis de una respuesta. Viaja en
 * {@code reanalysis.unavailable_reason} de la cola, para que el front sepa por que no muestra el boton.
 *
 * <p>El orden de las constantes es el orden en que se evaluan: la primera que aplica es la que viaja.</p>
 */
public enum ReanalysisUnavailableReason {

    /** La respuesta ya tiene nota. */
    GRADED,

    /** Vencio el plazo de correccion. */
    DEADLINE_PASSED,

    /** Vencio el plazo del profesor y la respuesta paso a manos de la IA (HU96). */
    HANDED_TO_AI,

    /** La sugerencia original todavia se esta pidiendo, o la pregunta no tiene a quien pedirsela. */
    NO_SUGGESTION,

    /** La pregunta no tiene la correccion con IA ({@code ai_correction}): el camino sin IA es deterministico. */
    NO_AI_CORRECTION,

    /**
     * La sugerencia vigente no paso por la IA: su {@code ai_outcome} falta o es {@code NOT_APPLIED} (curso sin IA,
     * camino con IA apagado o respuesta sospechosa). El Tema 07 tampoco aplicaria IA al re-analizar (contrato comun,
     * 2026-11-10).
     */
    NO_AI_RESULT,

    /** Ya hay un re-analisis en curso. */
    IN_PROGRESS,

    /** Se llego al tope de re-analisis por respuesta. */
    LIMIT_REACHED
}

package ar.edu.utn.frc.tup.p4.models;

import java.util.Map;

/**
 * Avisos de IA - Por que una respuesta abierta no tiene la correccion de la IA, como lo ve el profesor en la cola.
 * Viaja en {@code suggestion.unavailable_reason} con el estado {@code UNAVAILABLE} o con la sugerencia por terminos
 * que quedo cuando la IA fallo ({@code SUGGESTED} + {@code ai_outcome UNAVAILABLE}).
 *
 * <p>Le dice al profesor que puede hacer, nunca por que fallo el modelo (D20): la falla del proveedor, el plazo o una
 * salida invalida son todas {@link #TECHNICAL}. Los motivos de politica salen del {@code unavailable_reason} del Tema
 * 07 (contrato 4.70.0); uno que el Tema 07 sume despues, o uno ausente, es {@link #TECHNICAL}.</p>
 *
 * <p>Los valores son los de la tabla de referencia {@code teoricos.ai_unavailable_reasons}: sumar uno aca obliga a
 * sumarlo con un {@code INSERT} en una migracion nueva.</p>
 */
public enum AiUnavailableReason {

    /** El alumno dejo la respuesta en blanco: no hay nada que corregir y no se le pide nada al Tema 07. */
    BLANK_ANSWER,

    /**
     * El Tema 07 respondio {@code 404}: la correccion de abiertas esta apagada o el curso no se pudo resolver para la
     * organizacion. No se reintenta.
     */
    AI_DISABLED,

    /** La politica de la organizacion apago la correccion con IA ({@code FUNCTION_OFF}). */
    FUNCTION_OFF,

    /** La politica exige la key personal de un docente y no hay una ({@code FUNCTION_REQUIRES_TEACHER_KEY}). */
    TEACHER_KEY_REQUIRED,

    /** La key personal del docente esta suspendida ({@code KEY_SUSPENDED}). */
    TEACHER_KEY_SUSPENDED,

    /** La key personal del docente se quedo sin saldo ({@code KEY_NO_BALANCE}). */
    TEACHER_KEY_NO_BALANCE,

    /** Se llego a un tope de uso: el del alumno ({@code STUDENT_CAP}) o el del respaldo ({@code FALLBACK_CAP}). */
    USAGE_CAP,

    /**
     * Una falla tecnica: el Tema 07 o el modelo no respondieron, fallaron o respondieron algo que no se puede usar.
     * Tambien {@code DEPENDENCY_UNAVAILABLE} y cualquier motivo que el Tema 07 sume despues.
     */
    TECHNICAL;

    /** Los motivos de politica del Tema 07 (OpenAPI 4.70.0) que el profesor puede entender o resolver. */
    private static final Map<String, AiUnavailableReason> POLICY = Map.of(
            "FUNCTION_OFF", FUNCTION_OFF,
            "FUNCTION_REQUIRES_TEACHER_KEY", TEACHER_KEY_REQUIRED,
            "KEY_SUSPENDED", TEACHER_KEY_SUSPENDED,
            "KEY_NO_BALANCE", TEACHER_KEY_NO_BALANCE,
            "STUDENT_CAP", USAGE_CAP,
            "FALLBACK_CAP", USAGE_CAP);

    /**
     * El motivo para el {@code unavailable_reason} que mando el Tema 07 con {@code ai_outcome UNAVAILABLE}.
     *
     * @param policyReason el valor recibido, o {@code null} si no vino
     * @return el motivo conocido, o {@link #TECHNICAL} si no vino o es desconocido
     */
    public static AiUnavailableReason ofPolicy(final String policyReason) {
        return policyReason == null ? TECHNICAL : POLICY.getOrDefault(policyReason, TECHNICAL);
    }
}

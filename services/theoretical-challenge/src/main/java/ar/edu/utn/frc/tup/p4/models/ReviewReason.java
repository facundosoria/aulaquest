package ar.edu.utn.frc.tup.p4.models;

import java.util.Arrays;

/**
 * HU91 - Por que la sugerencia del Tema 07 queda para el profesor ({@code review_reason}). Le dice que
 * mirar primero; nunca es una nota.
 *
 * <p>Los cuatro primeros son del camino sin IA (LLM-EP12-H01); los siguientes, del camino con IA
 * (LLM-EP12-H02), que solo corre en un curso con IA y sobre lo que el camino sin IA dejo en duda. El
 * acuerdo del 2026-10-22 hizo que ese camino decidiera por similitud de embeddings, agregando
 * {@link #SEMANTIC_UNCERTAIN} para la zona gris. El acuerdo del 2026-10-23 (D19) lo cambio de nuevo: ahora
 * corrige con la rubrica del docente y agrega {@link #RUBRIC_MET} y {@link #RUBRIC_NOT_MET};
 * {@code SEMANTIC_*} y {@code JUDGED_*} ya no se producen, pero pueden llegar en respuestas guardadas antes.
 * El Tema 07 puede sumar valores sin avisar. Uno que no esta aca se muestra como {@link #REVIEW}: nunca
 * rompe la cola ni se interpreta como correcto (regla 5). En la base se guarda tal como llego, para no
 * perder el valor original.</p>
 */
public enum ReviewReason {

    /** La respuesta cubre los terminos clave del material. */
    FULL_COVERAGE,

    /** Franja de duda: puede ser una parafrasis que las reglas no reconocen. */
    PARTIAL_COVERAGE,

    /** Casi no usa los terminos clave. */
    NO_COVERAGE,

    /** No hay material que respalde la pregunta: la cola la muestra como "sin material para sugerir". */
    NO_SUPPORT,

    /** Con IA: la similitud con el material llega al umbral de aceptacion. Sugiere correcta. */
    SEMANTIC_MATCH,

    /** Con IA: la similitud queda debajo del umbral de rechazo. Sugiere incorrecta. */
    SEMANTIC_MISMATCH,

    /**
     * Con IA: en la zona gris decidio el modelo juez con confianza suficiente. Es el unico motivo que puede
     * venir con {@code needs_review: false}; igual el profesor confirma (HU91-CA5).
     */
    JUDGED_CONFIDENT,

    /** Con IA: en la zona gris el modelo juez no estuvo seguro. Sugiere incorrecta. */
    JUDGED_LOW_CONFIDENCE,

    /**
     * Con IA y el juez apagado: la similitud quedo en la zona gris y nadie pudo decidir. Siempre llega con
     * {@code correct: false} y {@code needs_review: true}. En la cola del docente se muestra como
     * "La IA no pudo decidir: revisar"; no se promueve sin profesor (no esta en {@code auto-promote-reasons}).
     */
    SEMANTIC_UNCERTAIN,

    /** Con IA por rubrica (D19): la respuesta cumple la rubrica del docente. Sugiere correcta. */
    RUBRIC_MET,

    /** Con IA por rubrica (D19): la respuesta no cumple la rubrica del docente. Sugiere incorrecta. */
    RUBRIC_NOT_MET,

    /** Un motivo que el Tema 07 sumo despues: se trata como "revisar". */
    REVIEW;

    /**
     * El motivo que se muestra para el que llego del Tema 07.
     *
     * @param received el {@code review_reason} guardado, o {@code null}
     * @return el motivo conocido, {@link #REVIEW} si es desconocido, o {@code null} si no hay
     */
    public static ReviewReason of(final String received) {
        if (received == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(reason -> reason != REVIEW && reason.name().equals(received))
                .findFirst()
                .orElse(REVIEW);
    }
}

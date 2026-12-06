package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;

import java.util.Arrays;

/**
 * D19 (acuerdo LLM-Teoricos 2026-10-23) - Que paso con el camino con IA del corrector del Tema 07 para una
 * respuesta abierta ({@code ai_outcome} de {@code OpenAnswerCorrection}, contrato 4.14.0).
 *
 * <p>Una falla tecnica nunca es una nota (D20): por eso {@link #UNAVAILABLE} no se asienta sin el profesor,
 * y un valor que el Tema 07 sume despues se trata tambien como {@link #UNAVAILABLE}, nunca como corregido.
 * Un {@code ai_outcome} ausente es una respuesta guardada antes de la 4.14.0: no es {@code UNAVAILABLE}, pero
 * tampoco es {@link #APPLIED}, asi que tampoco se asienta sola (lo decide {@code SuggestionPromotionPolicy}).</p>
 */
public enum AiOutcome {

    /** La IA corrigio con la rubrica del docente. Trae {@code score} y {@code justification}. */
    APPLIED,

    /** No correspondia corregir: curso sin IA, IA apagada o respuesta sospechosa. */
    NOT_APPLIED,

    /** Debia corregir y no pudo; no dice por que. Nunca se asienta sin el profesor (D20). */
    UNAVAILABLE;

    /** El nombre del campo en el detalle guardado y en el wire del Tema 07. */
    private static final String FIELD = "ai_outcome";

    /**
     * El resultado que informo el Tema 07. Un valor desconocido se trata como {@link #UNAVAILABLE}.
     *
     * @param received el {@code ai_outcome} recibido o guardado, o {@code null}
     * @return el resultado conocido, {@link #UNAVAILABLE} si es desconocido, o {@code null} si esta ausente
     */
    public static AiOutcome of(final String received) {
        if (received == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(outcome -> outcome.name().equals(received))
                .findFirst()
                .orElse(UNAVAILABLE);
    }

    /**
     * El {@code ai_outcome} guardado en el detalle de una sugerencia. Es la unica lectura de ese campo (review
     * PR #217): la vista, la cola, el re-analisis, la promocion y el puntaje sugerido leen lo mismo. Un valor que
     * no es texto se trata como ausente.
     *
     * @param detail el detalle de la sugerencia como arbol JSON, o {@code null}
     * @return el resultado como lo devuelve {@link #of}, o {@code null} si el detalle no lo trae
     */
    public static AiOutcome ofDetail(final JsonNode detail) {
        if (detail == null || !detail.path(FIELD).isString()) {
            return null;
        }
        return of(detail.path(FIELD).stringValue());
    }
}

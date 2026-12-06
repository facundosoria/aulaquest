package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * D21 (acuerdo LLM-Teoricos 2026-10-23) - El puntaje que sugiere el camino con IA por rubrica del Tema 07.
 *
 * <p>La respuesta trae un {@code score} de 0 a 1; el puntaje sugerido es ese {@code score} del maximo de la
 * pregunta, el mismo que ve el profesor en la cola y el que se asienta al aceptar. Sin {@code score} se cae en
 * la decision binaria de siempre: el maximo si es correcta, cero si no. Vive aparte para que no lo dupliquen la
 * vista (HU36) y el asiento (HU33/HU96) ni engorde esas clases.</p>
 *
 * <p><strong>Regla (review PR #129):</strong> el {@code score} solo cuenta cuando la IA corrigio de verdad
 * ({@code ai_outcome = APPLIED}); {@link #from} lo descarta en cualquier otro caso. Cuando hay {@code score},
 * manda {@code score} y es independiente de {@code correct}: es a proposito, porque la correccion con rubrica da
 * credito parcial, asi que una respuesta que la rubrica marca incorrecta ({@code correct = false},
 * {@code RUBRIC_NOT_MET}) puede sugerir un puntaje mayor a cero si el {@code score} lo dice. {@code correct} solo
 * decide el puntaje cuando no hay {@code score}. Igual el profesor confirma siempre y puede poner otro valor
 * (HU91-CA5).</p>
 *
 * <p><strong>Cambio a la D21 (2026-11-08, decision del dueno de Teoricos y del Tema 07):</strong> una sugerencia
 * lexica (sin {@code APPLIED}) con {@code review_reason = PARTIAL_COVERAGE}, sin {@code suspect_answer} y con
 * {@code coverage} numerica sugiere {@code coverage} del maximo. Antes sugeria 0 y el docente veia terminos
 * encontrados con 0,00 al lado. Cualquier otro motivo queda como estaba: {@code NO_COVERAGE} tampoco usa la
 * cobertura, porque incluye respuestas de menos de 3 terminos que pueden tener cobertura alta. La cola, el
 * historial y el asiento leen la fraccion por {@link #fraction}, asi que muestran y asientan el mismo numero.</p>
 */
public final class SuggestedScore {

    private SuggestedScore() {
    }

    /**
     * El {@code score} de 0 a 1 que la HU91 guardo en el detalle de la sugerencia.
     *
     * <p>Solo se lee cuando {@code ai_outcome = APPLIED} (review PR #129): el {@code score} vale como puntaje
     * solo si la IA corrigio de verdad. Un {@code NOT_APPLIED} con un {@code score} residual, un
     * {@code UNAVAILABLE}, un valor desconocido o un detalle sin {@code ai_outcome} (camino sin IA o respuesta
     * vieja) caen en la decision binaria de {@link #points}. Asi codigo y doc dicen lo mismo: {@code score}
     * manda solo con {@code APPLIED}.</p>
     *
     * @param detail el detalle de la sugerencia como arbol JSON
     * @return el {@code score}, o {@code null} si no corresponde leerlo
     */
    public static Double from(final JsonNode detail) {
        if (AiOutcome.ofDetail(detail) != AiOutcome.APPLIED) {
            return null;
        }
        final JsonNode score = detail.path("score");
        return score.isNumber() ? score.doubleValue() : null;
    }

    /**
     * La fraccion de 0 a 1 del maximo que sugiere una entrada de la cola: la que usan la vista y el asiento.
     *
     * @param detail la sugerencia guardada como arbol JSON
     * @param entry  la entrada de la cola, de donde salen {@code review_reason} y {@code suspect_answer}
     * @return la fraccion, o {@code null} para la decision binaria de {@link #points}
     */
    public static Double fraction(final JsonNode detail, final ManualCorrectionEntity entry) {
        return fraction(detail, entry.getSuggestionReason(), entry.getSuggestionSuspect());
    }

    /**
     * La fraccion de 0 a 1 del maximo que sugiere la respuesta del Tema 07.
     *
     * <p>Con {@code APPLIED}, el {@code score} de {@link #from}. Sin {@code APPLIED} (camino sin IA,
     * {@code NOT_APPLIED} o el respaldo lexico con {@code UNAVAILABLE}), la {@code coverage} solo si el motivo es
     * {@code PARTIAL_COVERAGE} y la respuesta no es sospechosa. En cualquier otro caso, {@code null}.</p>
     *
     * @param detail       la sugerencia guardada como arbol JSON
     * @param reviewReason el {@code review_reason} guardado, o {@code null}
     * @param suspect      el {@code suspect_answer} guardado, o {@code null}
     * @return la fraccion, o {@code null} para la decision binaria de {@link #points}
     */
    public static Double fraction(final JsonNode detail, final String reviewReason, final Boolean suspect) {
        if (AiOutcome.ofDetail(detail) == AiOutcome.APPLIED) {
            return from(detail);
        }
        if (ReviewReason.of(reviewReason) != ReviewReason.PARTIAL_COVERAGE || Boolean.TRUE.equals(suspect)) {
            return null;
        }
        final JsonNode coverage = detail.path("coverage");
        return coverage.isNumber() ? coverage.doubleValue() : null;
    }

    /**
     * El puntaje sugerido sobre el maximo de la pregunta, con los 2 decimales de la nota (CI-69).
     *
     * @param max     lo que vale la pregunta
     * @param score   la fraccion de 0 a 1 de {@link #fraction} ({@code score} o {@code coverage}), o {@code null}
     * @param correct la decision binaria cuando no hay fraccion
     * @return la fraccion x {@code max} acotado a {@code [0, max]}, o {@code max}/0 segun {@code correct}
     */
    public static BigDecimal points(final BigDecimal max, final Double score, final boolean correct) {
        if (score == null) {
            return correct ? max.setScale(GradeConsolidator.GRADE_SCALE, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(GradeConsolidator.GRADE_SCALE);
        }
        return max.multiply(BigDecimal.valueOf(score))
                .max(BigDecimal.ZERO).min(max)
                .setScale(GradeConsolidator.GRADE_SCALE, RoundingMode.HALF_UP);
    }
}

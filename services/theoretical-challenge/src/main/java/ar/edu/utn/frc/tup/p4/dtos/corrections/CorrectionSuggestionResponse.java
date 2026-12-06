package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * HU91-CA2 - La sugerencia del Tema 07 para una respuesta de la cola. No es una nota: hasta que el
 * profesor confirma, la respuesta sigue pendiente.
 *
 * <p>Solo para el profesor: los terminos y {@code suspect_answer} nunca van a la vista del alumno. Si el
 * estado no es {@code SUGGESTED}, todos los campos menos {@code status} y {@code unavailable_reason} viajan en
 * {@code null}.</p>
 *
 * @param status          en que punto esta la sugerencia
 * @param correct         si sugiere que la respuesta es correcta
 * @param suggestedPoints el puntaje que sugiere: el completo si es correcta, 0 si no
 * @param reviewReason    el motivo; uno desconocido viaja como {@code REVIEW}
 * @param source          quien sugirio: {@code LLM_SERVICE}
 * @param suspectAnswer   si la respuesta parece traer instrucciones dirigidas a un modelo
 * @param coverage        la proporcion de terminos clave presentes, de 0 a 1; nula con {@code APPLIED} (issue #202)
 * @param matchedTerms    los terminos clave hallados; nulos con {@code APPLIED} (issue #202)
 * @param missingTerms    los terminos clave faltantes; nulos con {@code APPLIED} (issue #202)
 * @param needsReview     si el Tema 07 pide que la revise el profesor; desde la 4.14.0 siempre {@code true}.
 *                        Igual nunca se aplica sola (HU91-CA5)
 * @param correctionPath  que camino la resolvio: {@code NO_AI} o {@code AI}
 * @param aiOutcome       D19: {@code APPLIED}, {@code NOT_APPLIED} o {@code UNAVAILABLE} del camino con IA por rubrica
 * @param score           D19: puntaje sugerido de 0 a 1 de la IA, solo con {@code APPLIED}; no es una nota
 * @param justification   D19: fundamento de la IA, solo con {@code APPLIED}. Solo para el profesor; nunca al alumno
 * @param criteriaScores  D24: desglose por criterio de la rubrica, en el orden de la pregunta; nulo sin criterios
 * @param rubricScore     Penalizaciones: puntaje de la rubrica antes de descontar, de 0 a 1; nulo sin penalizaciones
 * @param rubricPoints    Penalizaciones: {@code rubric_score} en puntos de la pregunta, con 2 decimales
 * @param penaltyScores   Penalizaciones: cuanto desconto cada una, en el orden de la pregunta; nulo sin penalizaciones
 * @param unavailableReason Avisos de IA: por que no hay correccion de la IA, con status {@code UNAVAILABLE} o con
 *                        {@code SUGGESTED} y {@code ai_outcome UNAVAILABLE}; nulo en el resto
 */
@Schema(description = "HU91: sugerencia del Tema 07 para la respuesta. No es una nota; el profesor confirma siempre. "
        + "Solo para el profesor")
public record CorrectionSuggestionResponse(

        @Schema(description = "REQUESTED: pedida, sin respuesta todavia. SUGGESTED: hay sugerencia. UNAVAILABLE: el "
                + "Tema 07 fallo, se corrige sin sugerencia. NO_ORIGIN: la pregunta no viene del generador, sin "
                + "material para sugerir", example = "SUGGESTED")
        SuggestionStatus status,

        @Schema(description = "Si sugiere que la respuesta es correcta", nullable = true, example = "true")
        Boolean correct,

        @Schema(description = "Puntaje sugerido, con 2 decimales: score x el puntaje de la pregunta con APPLIED; "
                + "coverage x el puntaje en una PARTIAL_COVERAGE sin IA y no sospechosa; si no, el completo si es "
                + "correcta y 0 si no", nullable = true,
                example = "25.00")
        @JsonProperty("suggested_points")
        BigDecimal suggestedPoints,

        @Schema(description = "Motivo. NO_SUPPORT se muestra como 'sin material para sugerir'; SEMANTIC_UNCERTAIN, la "
                + "zona gris con el juez apagado, como 'La IA no pudo decidir: revisar'; REVIEW es un motivo nuevo del "
                + "Tema 07 y se trata como 'revisar'", nullable = true, example = "FULL_COVERAGE")
        @JsonProperty("review_reason")
        ReviewReason reviewReason,

        @Schema(description = "Quien sugirio", nullable = true, example = "LLM_SERVICE")
        String source,

        @Schema(description = "Si la respuesta parece traer instrucciones dirigidas a un modelo: hay que mirarla con "
                + "atencion. No cambia la sugerencia", nullable = true, example = "false")
        @JsonProperty("suspect_answer")
        Boolean suspectAnswer,

        @Schema(description = "Proporcion de terminos clave presentes, de 0 a 1, del camino sin IA. Nula sin material "
                + "y con ai_outcome APPLIED: ahi manda la rubrica (issue #202)", nullable = true, example = "0.8")
        Double coverage,

        @Schema(description = "Terminos clave hallados en la respuesta, del camino sin IA. Nulos con ai_outcome "
                + "APPLIED (issue #202)", nullable = true)
        @JsonProperty("matched_terms")
        List<String> matchedTerms,

        @Schema(description = "Terminos clave que faltan en la respuesta, del camino sin IA. Nulos con ai_outcome "
                + "APPLIED (issue #202)", nullable = true)
        @JsonProperty("missing_terms")
        List<String> missingTerms,

        @Schema(description = "Si el Tema 07 pide revision. Desde la 4.14.0 viaja siempre true: el juez seguro con "
                + "false quedo apagado, asi que la nota la confirma siempre el profesor. Nulo en sugerencias "
                + "guardadas antes de que se registrara", nullable = true, example = "true")
        @JsonProperty("needs_review")
        Boolean needsReview,

        @Schema(description = "Camino que resolvio la sugerencia: NO_AI (cobertura de terminos) o AI (rubrica del "
                + "docente)", nullable = true, example = "NO_AI")
        @JsonProperty("correction_path")
        String correctionPath,

        @Schema(description = "D19: que paso con la IA por rubrica. APPLIED: corrigio; NOT_APPLIED: no correspondia; "
                + "UNAVAILABLE: debia corregir y no pudo (mostrar 'La IA no pudo corregir esta respuesta', sin el "
                + "motivo). Con status SUGGESTED y UNAVAILABLE, la IA no pudo corregir y la sugerencia es la de "
                + "terminos clave (sin score ni justificacion); con status UNAVAILABLE no hay sugerencia. "
                + "Solo llega uno de esos tres valores: uno que el Tema 07 sume despues se manda como UNAVAILABLE. "
                + "Solo para el profesor", nullable = true, example = "APPLIED")
        @JsonProperty("ai_outcome")
        String aiOutcome,

        @Schema(description = "D19: puntaje sugerido por la IA, de 0 a 1 (solo con APPLIED). No es una nota; "
                + "suggested_points ya lo lleva al puntaje de la pregunta. Solo para el profesor", nullable = true,
                example = "0.75")
        Double score,

        @Schema(description = "D19: fundamento de la IA para el profesor (solo con APPLIED). Nunca llega al alumno "
                + "ni a los logs; se muestra como texto", nullable = true)
        String justification,
        @Schema(description = "D24: desglose por criterio de la rubrica (solo con APPLIED y una rubrica con "
                + "criterios), en el orden de la pregunta. score ya es el total ponderado. Solo para el profesor",
                nullable = true)
        @JsonProperty("criteria_scores")
        List<CriterionScoreResponse> criteriaScores,
        @Schema(description = "Penalizaciones: puntaje de la rubrica antes de descontar, de 0 a 1 (solo con APPLIED y "
                + "una pregunta con penalizaciones). score y suggested_points ya son el neto. Solo para el profesor",
                nullable = true, example = "0.8")
        @JsonProperty("rubric_score")
        Double rubricScore,
        @Schema(description = "Penalizaciones: rubric_score en puntos de la pregunta, con 2 decimales. El neto "
                + "(suggested_points) es este menos los descuentos, nunca menos de 0; por el redondeo de cada "
                + "descuento puede diferir en centesimos. Solo para el profesor", nullable = true, example = "8.00")
        @JsonProperty("rubric_points")
        BigDecimal rubricPoints,
        @Schema(description = "Penalizaciones: descuento por cada regla, en el orden de la pregunta (solo con "
                + "APPLIED y una pregunta con penalizaciones). Solo para el profesor", nullable = true)
        @JsonProperty("penalty_scores")
        List<PenaltyScoreResponse> penaltyScores,
        @Schema(description = "Avisos de IA: por que no hay correccion de la IA. Viaja siempre con status UNAVAILABLE "
                + "(no hay sugerencia) y con status SUGGESTED + ai_outcome UNAVAILABLE (la sugerencia es la de terminos "
                + "clave); nulo en el resto. BLANK_ANSWER: el alumno no respondio. AI_DISABLED: la IA no esta disponible "
                + "para el curso (404 del Tema 07: la correccion de abiertas esta apagada o no se pudo resolver el "
                + "curso, incluso por una falla momentanea de Courses); no se reintenta. FUNCTION_OFF: la organizacion "
                + "apago la correccion con IA. "
                + "TEACHER_KEY_REQUIRED: la organizacion exige la key personal de un docente y no hay. "
                + "TEACHER_KEY_SUSPENDED: la key personal del docente esta suspendida. TEACHER_KEY_NO_BALANCE: la key "
                + "personal del docente no tiene saldo. USAGE_CAP: se llego a un tope de uso de IA. TECHNICAL: la IA no "
                + "respondio o fallo (y cualquier motivo nuevo). Nunca dice el motivo interno del modelo. Solo para el "
                + "profesor", nullable = true, example = "TEACHER_KEY_NO_BALANCE")
        @JsonProperty("unavailable_reason")
        AiUnavailableReason unavailableReason) {
}

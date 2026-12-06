package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Una respuesta abierta que espera la nota de un profesor (HU36-CA1).
 *
 * <p>Trae el enunciado y la respuesta completos para que el front los muestre sin pedir
 * nada mas. D25: la correccion deja de ser a ciegas (reemplaza HU56 / CI-75 en la cola) y cada
 * respuesta trae el {@code student_id} de su entrega; el nombre lo busca el front en Usuarios.
 * La antiguedad es el orden de la lista.</p>
 *
 * <p>El plazo de correccion (HU82) sigue viajando solo como {@code due_soon}; el vencimiento
 * concreto va por contenido, en {@link PendingByContentResponse#nextDueAt()}.</p>
 *
 * @param correctionId el identificador con el que se corrige (HU36-CA2)
 * @param contentId    el contenido al que pertenece la pregunta
 * @param challengeId  HU123: el desafio del motor al que pertenece el contenido (HU64), o null
 * @param statement    el enunciado de la pregunta
 * @param instructions la consigna de la pregunta abierta
 * @param rubric       la rubrica de correccion, o {@code null} si la pregunta no tiene
 * @param points       cuanto vale la pregunta en el contenido
 * @param answer       lo que escribio el alumno, o {@code null} si no la contesto
 * @param gradeScale   HU71: la escala en la que el profesor carga y lee la nota, 10 o 100; el
 *                     puntaje y la nota que se envian siguen siempre sobre 100
 * @param dueSoon      HU82: si la correccion vence dentro del aviso configurado (12 h por defecto)
 * @param suggestion   HU91: la sugerencia del Tema 07, o {@code null} si la respuesta se encolo antes de HU91
 * @param handedToAi   HU96: si ya vencio el plazo del profesor y la respuesta paso a manos de la IA; como
 *                     {@code due_soon}, no viaja el instante
 * @param integrityFlags HU115: alertas abiertas o contactadas de esta pregunta en esta entrega
 * @param currentScore HU123: la nota ya asentada, de 0 a {@code points}, en la misma unidad que {@code points} y
 *                     que la nota del POST; solo con include_graded
 * @param teacherFeedback HU123 / HU121: la devolucion del profesor de una ya corregida; solo con include_graded
 * @param studentId    D25: el alumno de la entrega (D22); null solo en un despacho del motor sin borrador (HU16-CA5)
 * @param reanalysis   re-analisis: el estado del ultimo re-analisis de la sugerencia y si se puede pedir otro
 */
@Schema(description = "Una respuesta abierta pendiente de correccion, con el alumno de la entrega (D25)")
public record PendingCorrectionResponse(


        @Schema(description = "Identificador de la respuesta a corregir", example = "5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58")
        @JsonProperty("correction_id")
        UUID correctionId,

        @Schema(description = "Contenido al que pertenece la pregunta", example = "c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d")
        @JsonProperty("content_id")
        UUID contentId,

        @Schema(description = "HU123: desafio del motor al que pertenece el contenido (HU64), para agrupar la cola "
                + "con el nombre que da el motor. Nulo si el contenido no tiene desafio", nullable = true,
                example = "7a1c3e5f-2b4d-4f6a-8c0e-1d3f5b7a9c2e")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Enunciado de la pregunta")
        String statement,

        @Schema(description = "Consigna de la pregunta abierta")
        String instructions,

        @Schema(description = "Rubrica de correccion, si la pregunta la tiene", nullable = true)
        String rubric,

        @Schema(description = "Puntaje maximo de la pregunta", example = "25.00")
        BigDecimal points,

        @Schema(description = "Respuesta del alumno, completa; nula si no contesto", nullable = true)
        String answer,

        @Schema(description = "HU71: escala en la que el profesor carga y lee la nota, 10 o 100. Solo de presentacion: "
                + "'points' y la nota del POST viajan siempre sobre 100", example = "100")
        @JsonProperty("grade_scale")
        int gradeScale,

        @Schema(description = "HU82: true si el plazo de correccion vence dentro del aviso (12 h por defecto). "
                + "Lo que ya vencio no esta en la cola. No viaja el instante: el vencimiento concreto va por "
                + "contenido (next_due_at)", example = "false")
        @JsonProperty("due_soon")
        boolean dueSoon,

        @Schema(description = "HU91: sugerencia del Tema 07; nula si la respuesta se encolo antes de HU91",
                nullable = true)
        CorrectionSuggestionResponse suggestion,

        @Schema(description = "HU96: true si ya vencio el plazo del profesor y la respuesta paso a manos de la IA. "
                + "Si tiene una sugerencia usable, el sistema la asienta al cierre (next_editable_until del "
                + "contenido); si no, el profesor tiene que corregirla antes. No viaja el instante (HU82)",
                example = "false")
        @JsonProperty("handed_to_ai")
        boolean handedToAi,

        @Schema(description = "HU115: alertas abiertas o contactadas de esta pregunta en esta entrega")
        @JsonProperty("integrity_flags")
        long integrityFlags,

        @Schema(description = "HU123: la nota ya asentada, de 0 a points: la misma unidad que points y que la nota "
                + "del POST (la escala de 100 del contenido, no un porcentaje de la pregunta). Solo viaja con "
                + "include_graded; nula si la "
                + "respuesta todavia espera nota", nullable = true, example = "20.00")
        @JsonProperty("current_score")
        BigDecimal currentScore,

        @Schema(description = "HU123 / HU121: la devolucion que el profesor le dejo al alumno. Solo viaja con "
                + "include_graded; nula si no dejo ninguna o si la respuesta espera nota", nullable = true)
        @JsonProperty("teacher_feedback")
        String teacherFeedback,

        @Schema(description = "D25: el alumno de la entrega, para buscar su nombre en Usuarios. Nulo solo en un "
                + "despacho del motor sin borrador (HU16-CA5)", nullable = true,
                example = "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
        @JsonProperty("student_id")
        String studentId,

        @Schema(description = "Re-analisis: el estado del ultimo nuevo analisis de la IA pedido para esta respuesta, "
                + "cuantos se pidieron, el tope y si hoy se puede pedir otro (el front muestra el boton solo con "
                + "available true). El contexto que escribio el profesor no viaja")
        ReanalysisResponse reanalysis) {

}

package ar.edu.utn.frc.tup.p4.dtos.corrections;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * CI-75 / HU56: una respuesta con nota asentada, sin identidad ni tiempos de entrega.
 *
 * @param correctionId UUID aleatorio para rectificar por la ruta de HU34
 * @param contentId contenido del profesor
 * @param questionId identificador de content_items compartido por todas las respuestas de la pregunta
 * @param questionNumber posicion de la pregunta en el contenido, desde 1
 * @param questionType tipo de respuesta rectificable
 * @param statement enunciado visto
 * @param instructions consigna vista
 * @param rubric rubrica vigente, o null
 * @param points puntaje maximo vigente
 * @param gradeScale escala de presentacion del contenido
 * @param answer texto respondido, o null
 * @param currentScore puntaje ya asentado
 * @param gradedBy autoridad que asento la nota
 * @param suggestion sugerencia de IA con el mismo contrato que la cola pendiente, o null
 */
@Schema(description = "Respuesta con nota asentada, anonima y ordenada por correction_id")
public record SettledAnswerResponse(
        @JsonProperty("correction_id") UUID correctionId,
        @JsonProperty("content_id") UUID contentId,
        @Schema(description = "Identificador de la pregunta del contenido, compartido entre entregas")
        @JsonProperty("question_id") Long questionId,
        @Schema(description = "Posicion de la pregunta en el cuestionario, desde 1")
        @JsonProperty("question_number") Integer questionNumber,
        @Schema(allowableValues = {"OPEN_ANSWER", "SHORT_ANSWER"})
        @JsonProperty("question_type") ItemType questionType,
        String statement,
        String instructions,
        String rubric,
        BigDecimal points,
        @JsonProperty("grade_scale") int gradeScale,
        String answer,
        @JsonProperty("current_score") BigDecimal currentScore,
        @Schema(allowableValues = {"TEACHER", "AI", "AUTO"})
        @JsonProperty("graded_by") String gradedBy,
        @Schema(nullable = true) CorrectionSuggestionResponse suggestion) {
}

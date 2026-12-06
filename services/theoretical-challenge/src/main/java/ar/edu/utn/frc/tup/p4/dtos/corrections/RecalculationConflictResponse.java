package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * HU53, CI-70/CI-75: una decision docente pendiente, identificada sin revelar alumno ni intento.
 * @param correctionId id anonimo para resolver por HU34
 * @param contentId contenido del profesor
 * @param statement enunciado que vio el alumno
 * @param pointsObtained puntaje docente conservado
 * @param currentPoints maximo de la revision vigente
 * @param pendingPoints menor maximo incompatible pendiente de resolver
 * @param gradeScale escala de presentacion; los puntajes siguen sobre 100
 */
@Schema(description = "Puntaje manual incompatible con un recalculo pendiente, sin datos del alumno")
public record RecalculationConflictResponse(
        @JsonProperty("correction_id") UUID correctionId,
        @JsonProperty("content_id") UUID contentId,
        String statement,
        @JsonProperty("points_obtained") BigDecimal pointsObtained,
        @JsonProperty("current_points") BigDecimal currentPoints,
        @JsonProperty("pending_points") BigDecimal pendingPoints,
        @JsonProperty("grade_scale") int gradeScale) {
}

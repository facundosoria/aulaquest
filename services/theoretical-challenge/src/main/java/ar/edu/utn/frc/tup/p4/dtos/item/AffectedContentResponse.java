package ar.edu.utn.frc.tup.p4.dtos.item;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * HU51 (CI-72): un contenido que recalcularia la edicion, con su curso y su cantidad de entregas.
 *
 * <p>No trae alumnos ni entregas: la HU pide mostrar curso y cantidad, nada mas.</p>
 *
 * @param contentId      el contenido
 * @param courseCohortId su cohorte de Cursos, o {@code null} si no tiene curso identificado
 * @param submissions    las entregas de ese contenido que se recalcularian
 */
@Schema(description = "HU51: un contenido afectado por la edicion. Sin datos de alumnos.")
public record AffectedContentResponse(
        @JsonProperty("content_id")
        @Schema(description = "El contenido que usa la pregunta")
        UUID contentId,
        @JsonProperty("course_cohort_id")
        @JsonInclude(JsonInclude.Include.ALWAYS)
        @Schema(description = "La cohorte del contenido; null si no tiene curso identificado", nullable = true)
        UUID courseCohortId,
        @Schema(description = "Entregas de ese contenido que se recalcularian")
        int submissions) {
}

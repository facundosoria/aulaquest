package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * Creador de desafios: el borrador completo que el profesor guarda.
 *
 * @param courseCohortId el curso del desafio, o {@code null} si se arma sin curso
 * @param content        el cuestionario como JSON libre; su tamano maximo se valida en el servicio
 */
public record SaveQuizDraftRequest(
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @Schema(implementation = Object.class, description = "El cuestionario como JSON libre; el back solo valida su tamano",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        JsonNode content) {
}

package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * Una version del cuestionario de un desafio con intentos en el curso, para elegir que respuestas rectificar.
 *
 * @param contentId     la version, que se pasa como {@code content_id} a {@code GET /corrections/settled}
 * @param versionNumber numero de version, el mismo del historial del desafio
 * @param attempts      entregas de esa version
 */
@Schema(description = "Version del cuestionario con intentos en el curso")
public record SettledVersionResponse(

        @Schema(description = "Version del cuestionario", example = "c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d")
        @JsonProperty("content_id")
        UUID contentId,

        @Schema(description = "Numero de version, el mismo del historial del desafio", example = "2")
        @JsonProperty("version_number")
        long versionNumber,

        @Schema(description = "Entregas de esa version", example = "14")
        long attempts) {
}

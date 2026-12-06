package ar.edu.utn.frc.tup.p4.dtos.library;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * D24 T-R4 - Un criterio suelto de la biblioteca, en su version vigente. Para cargarlo en una pregunta, el front
 * copia {@code key}, {@code name} y {@code description}, le pone el peso y guarda {@code id} y {@code version} en
 * {@code criteria[i].saved_criterion_ref}.
 *
 * @param id          el criterio guardado
 * @param version     su version vigente
 * @param key         la clave del criterio
 * @param name        el nombre visible
 * @param description que mira el criterio
 * @param updatedAt   cuando se escribio la version vigente
 */
@Schema(description = "D24 T-R4: criterio suelto de la biblioteca del curso, en su version vigente. "
        + "Solo para docentes del curso")
public record SavedCriterionResponse(
        @Schema(description = "Id del criterio guardado") UUID id,
        @Schema(description = "Version vigente, desde 1", example = "1") int version,
        @Schema(description = "Clave del criterio", example = "concepto") String key,
        @Schema(description = "Nombre visible", example = "Concepto") String name,
        @Schema(description = "Que mira el criterio") String description,
        @Schema(description = "Cuando se escribio la version vigente")
        @JsonProperty("updated_at") Instant updatedAt) {

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedCriterionResponse[id=" + id + ", version=" + version + ", textos=omitidos]";
    }
}

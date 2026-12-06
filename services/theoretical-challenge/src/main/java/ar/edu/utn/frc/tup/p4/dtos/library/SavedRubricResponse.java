package ar.edu.utn.frc.tup.p4.dtos.library;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * D24 T-R4 - Una rubrica de la biblioteca, en su version vigente. Para cargarla en una pregunta, el front copia
 * los criterios y la instruccion general, y guarda {@code id} y {@code version} en {@code saved_rubric_ref}.
 *
 * @param id                  la rubrica guardada
 * @param version             su version vigente
 * @param name                el nombre visible
 * @param description         para que sirve, o {@code null}
 * @param generalInstructions la instruccion general, o {@code null}
 * @param criteria            sus criterios, en orden
 * @param updatedAt           cuando se escribio la version vigente
 */
@Schema(description = "D24 T-R4: rubrica de la biblioteca del curso, en su version vigente. "
        + "Solo para docentes del curso")
public record SavedRubricResponse(
        @Schema(description = "Id de la rubrica guardada") UUID id,
        @Schema(description = "Version vigente, desde 1", example = "1") int version,
        @Schema(description = "Nombre visible", example = "Rubrica de pilas") String name,
        @Schema(description = "Para que sirve", types = {SchemaTypes.STRING, SchemaTypes.NULL}) String description,
        @Schema(description = "Instruccion general para todos los criterios", types = {SchemaTypes.STRING, SchemaTypes.NULL})
        @JsonProperty("general_instructions") String generalInstructions,
        @Schema(description = "Sus criterios, en orden") List<SavedRubricCriterionResponse> criteria,
        @Schema(description = "Cuando se escribio la version vigente")
        @JsonProperty("updated_at") Instant updatedAt) {

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedRubricResponse[id=" + id + ", version=" + version + ", criteria="
                + (criteria == null ? 0 : criteria.size()) + ", textos=omitidos]";
    }
}

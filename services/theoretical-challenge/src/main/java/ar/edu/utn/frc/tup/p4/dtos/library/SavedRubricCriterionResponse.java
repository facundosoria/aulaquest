package ar.edu.utn.frc.tup.p4.dtos.library;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * D24 T-R4 - Un criterio de una rubrica guardada, con la version del criterio suelto que usa. Para cargarlo en
 * una pregunta, el front copia el texto y el peso, y guarda {@code saved_criterion_id} y
 * {@code saved_criterion_version} en {@code criteria[i].saved_criterion_ref}.
 *
 * @param savedCriterionId      el criterio guardado
 * @param savedCriterionVersion la version que usa la rubrica
 * @param key                   la clave del criterio
 * @param name                  el nombre visible
 * @param description           que mira el criterio
 * @param weight                su peso sobre 100
 */
@Schema(description = "D24 T-R4: criterio de una rubrica guardada")
public record SavedRubricCriterionResponse(
        @Schema(description = "Id del criterio guardado")
        @JsonProperty("saved_criterion_id") UUID savedCriterionId,
        @Schema(description = "Version del criterio que usa la rubrica", example = "1")
        @JsonProperty("saved_criterion_version") int savedCriterionVersion,
        @Schema(description = "Clave del criterio", example = "concepto") String key,
        @Schema(description = "Nombre visible", example = "Concepto") String name,
        @Schema(description = "Que mira el criterio") String description,
        @Schema(description = "Peso sobre 100", example = "60") BigDecimal weight) {

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedRubricCriterionResponse[savedCriterionId=" + savedCriterionId + ", weight=" + weight
                + ", textos=omitidos]";
    }
}

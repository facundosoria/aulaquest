package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * Detalle por pregunta de un intento corregido (HU62): cuanto obtuvo el alumno y
 * cuanto valia. Se identifica por la version de la pregunta ({@code item_version_id}),
 * que es la misma que trae la vista del alumno, para poder emparejarlas.
 *
 * @param itemVersionId  la version de la pregunta corregida
 * @param pointsObtained lo obtenido, de {@code -pointsPossible} a {@code +pointsPossible}; null si esta pendiente
 * @param pointsPossible lo que valia la pregunta en el contenido
 */
@Schema(description = "Detalle por pregunta de un intento corregido")
public record AttemptResultItem(@JsonProperty("item_version_id") Long itemVersionId,
                                @Schema(types = {"number", "null"},
                                        description = "Lo obtenido, sobre 100 como el puntaje de la pregunta (HU71). "
                                                + "HU30-CA2: null si la pregunta espera la correccion de un profesor; "
                                                + "es un caso normal, no un error",
                                        example = "87.55")
                                @JsonProperty("points_obtained") BigDecimal pointsObtained,
                                @Schema(description = "Lo que valia la pregunta, sobre 100 aunque la escala sea 10 "
                                        + "(HU71)", example = "87.55")
                                @JsonProperty("points_possible") BigDecimal pointsPossible) {
}

package ar.edu.utn.frc.tup.p4.dtos.common;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

/**
 * Un campo invalido dentro del mapa de errores de {@code ErrorApi} (issue #93).
 *
 * <p>No lleva el valor que mando quien llama: puede ser un dato personal.</p>
 *
 * @param field  el campo como viaja en el wire, en snake_case
 * @param code   el codigo de validacion compartido por los 13 servicios ({@code VALIDATION_REQUIRED}, ...)
 * @param params datos variables ({@code min}, {@code max}, {@code allowed}) y, en las reglas de pregunta,
 *               {@code rule} con el codigo punteado de siempre
 */
@Schema(description = "Un campo invalido (issue #93)")
public record FieldErrorApi(
        @Schema(description = "El campo como viaja en el wire, en snake_case", example = "criterion.blanks")
        String field,
        @Schema(description = "Codigo de validacion compartido", example = "VALIDATION_REQUIRED")
        String code,
        @Schema(description = "Datos variables de la regla; 'rule' conserva el codigo punteado y los limites "
                + "se informan cuando son conocidos. Los nombres de parametros mantienen camelCase",
                example = "{\"rule\": \"item.criterion.cloze.blanks_required\"}")
        Map<String, Object> params) {
}

package ar.edu.utn.frc.tup.p4.dtos.library;

import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * D24 T-R4 - Un criterio suelto para guardar en la biblioteca del curso, sin peso: el peso es de la rubrica o de
 * la pregunta que lo usa. Mismas reglas y codigos de error que un criterio de la pregunta
 * ({@link RubricCriteriaRules}).
 *
 * @param key         la clave del criterio
 * @param name        el nombre visible
 * @param description que mira el criterio
 * @param expectedVersion version esperada al editar, o null para conservar el comportamiento sin control de version
 */
@Schema(description = "D24 T-R4: criterio suelto de la biblioteca del curso. Solo para docentes del curso")
public record SavedCriterionRequest(
        @Schema(description = "Clave del criterio: minusculas, digitos y _, de 1 a 40", example = "concepto")
        @NotNull(message = RubricCriteriaRules.CODE + "criteria_key_invalid")
        @Pattern(regexp = RubricCriteriaRules.KEY_REGEX, message = RubricCriteriaRules.CODE + "criteria_key_invalid")
        String key,
        @Schema(description = "Nombre visible, hasta 100 caracteres (code points)", example = "Concepto",
                maxLength = RubricCriteriaRules.MAX_NAME_LENGTH)
        @NotBlank(message = RubricCriteriaRules.CODE + "criteria_name_required")
        @CodePointLength(max = RubricCriteriaRules.MAX_NAME_LENGTH, message = RubricCriteriaRules.CODE + "criteria_name_too_long")
        String name,
        @Schema(description = "Que mira el criterio, hasta 1000 caracteres (code points)",
                example = "Explica que es una pila y su orden LIFO", maxLength = RubricCriteriaRules.MAX_DESCRIPTION_LENGTH)
        @NotBlank(message = RubricCriteriaRules.CODE + "criteria_description_required")
        @CodePointLength(max = RubricCriteriaRules.MAX_DESCRIPTION_LENGTH,
                message = RubricCriteriaRules.CODE + "criteria_description_too_long")
        String description,
        @Schema(types = {"integer", "null"}, description = "DOC-02: version esperada, opcional y solo comprobada en PUT; "
                + "si difiere de la vigente bajo bloqueo, responde 409. Ausente conserva el comportamiento anterior. "
                + "`version` es alias de `expected_version` (H-40): si llegan los dos, gana `expected_version`")
        @JsonProperty("expected_version") Integer expectedVersion) {

    /**
     * Lee el cuerpo del pedido. {@code version} es alias de {@code expected_version} (H-40): si llegan los dos, gana
     * {@code expected_version}, sin importar el orden del JSON.
     *
     * @param key             la clave del criterio
     * @param name            el nombre visible
     * @param description     que mira el criterio
     * @param expectedVersion el campo {@code expected_version}, o {@code null}
     * @param version         el alias {@code version}, o {@code null}
     * @return el pedido con la version esperada que corresponde
     */
    @JsonCreator
    public static SavedCriterionRequest fromBody(@JsonProperty("key") String key, @JsonProperty("name") String name,
                                                 @JsonProperty("description") String description,
                                                 @JsonProperty("expected_version") Integer expectedVersion,
                                                 @JsonProperty("version") Integer version) {
        return new SavedCriterionRequest(key, name, description, expectedVersion != null ? expectedVersion : version);
    }

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedCriterionRequest[textos=omitidos]";
    }
}

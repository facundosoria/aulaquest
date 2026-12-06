package ar.edu.utn.frc.tup.p4.dtos.library;

import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * Penalizaciones (2026-11-12) - Una penalizacion suelta para guardar en la biblioteca del curso, sin peso: el
 * porcentaje que descuenta es del conjunto o de la pregunta que la usa. Mismas reglas que una penalizacion de la
 * pregunta ({@link RubricCriteriaRules#validatePenalties}), con sus codigos {@code penalties_*}.
 *
 * @param key             la clave de la penalizacion
 * @param name            el nombre visible
 * @param description     que regla tiene que cumplir la respuesta
 * @param expectedVersion version esperada al editar, o {@code null} para no controlarla
 */
@Schema(description = "Penalizaciones: penalizacion suelta de la biblioteca del curso. Solo para docentes del curso")
public record SavedPenaltyRequest(
        @Schema(description = "Clave de la penalizacion: minusculas, digitos y _, de 1 a 40", example = "sin_ejemplo")
        @NotNull(message = RubricCriteriaRules.CODE + "penalties_key_invalid")
        @Pattern(regexp = RubricCriteriaRules.KEY_REGEX, message = RubricCriteriaRules.CODE + "penalties_key_invalid")
        String key,
        @Schema(description = "Nombre visible, hasta 100 caracteres (code points)", example = "Sin ejemplo",
                maxLength = RubricCriteriaRules.MAX_NAME_LENGTH)
        @NotBlank(message = RubricCriteriaRules.CODE + "penalties_name_required")
        @CodePointLength(max = RubricCriteriaRules.MAX_NAME_LENGTH,
                message = RubricCriteriaRules.CODE + "penalties_name_too_long")
        String name,
        @Schema(description = "Que regla tiene que cumplir la respuesta, hasta 1000 caracteres (code points)",
                example = "La respuesta tiene que incluir un ejemplo de codigo",
                maxLength = RubricCriteriaRules.MAX_DESCRIPTION_LENGTH)
        @NotBlank(message = RubricCriteriaRules.CODE + "penalties_description_required")
        @CodePointLength(max = RubricCriteriaRules.MAX_DESCRIPTION_LENGTH,
                message = RubricCriteriaRules.CODE + "penalties_description_too_long")
        String description,
        @Schema(types = {"integer", "null"}, description = "DOC-02: version esperada, opcional y solo comprobada en PUT; "
                + "si difiere de la vigente bajo bloqueo, responde 409 library.version_stale")
        @JsonProperty("expected_version") Integer expectedVersion) {

    /**
     * El mismo texto con la forma de un criterio suelto: la biblioteca guarda los dos tipos igual.
     *
     * @return el pedido como criterio suelto
     */
    public SavedCriterionRequest asEntry() {
        return new SavedCriterionRequest(key, name, description, expectedVersion);
    }

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedPenaltyRequest[textos=omitidos]";
    }
}

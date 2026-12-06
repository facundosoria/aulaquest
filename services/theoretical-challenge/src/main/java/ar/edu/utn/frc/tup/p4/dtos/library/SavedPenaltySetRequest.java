package ar.edu.utn.frc.tup.p4.dtos.library;

import ar.edu.utn.frc.tup.p4.entities.SavedRubricVersionEntity;
import ar.edu.utn.frc.tup.p4.validation.SavedPenaltySetPenalties;
import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;

import java.util.List;

/**
 * Penalizaciones (2026-11-12) - Un conjunto de penalizaciones para guardar en la biblioteca del curso. Sus
 * penalizaciones siguen las reglas de la pregunta ({@link RubricCriteriaRules#validatePenalties}): de 1 a 10, claves
 * sin repetir y porcentajes que suman hasta 100. A diferencia de una rubrica, no tiene texto propio: un conjunto sin
 * penalizaciones no sirve para nada ({@code library.penalty_set.content_required}).
 *
 * @param name            el nombre visible
 * @param description     para que sirve, o {@code null}
 * @param penalties       las penalizaciones, en orden; ausente o {@code null} queda vacia
 * @param expectedVersion version esperada al editar, o {@code null} para no controlarla
 */
@SavedPenaltySetPenalties
@Schema(description = "Penalizaciones: conjunto de penalizaciones de la biblioteca del curso. Solo para docentes del "
        + "curso")
public record SavedPenaltySetRequest(
        @Schema(description = "Nombre visible, hasta 100 caracteres (code points)", example = "Formato del informe",
                maxLength = SavedRubricVersionEntity.NAME_LENGTH)
        @NotBlank(message = "library.penalty_set.name_required")
        @CodePointLength(max = SavedRubricVersionEntity.NAME_LENGTH, message = "library.penalty_set.name_too_long")
        String name,
        @Schema(description = "Para que sirve, hasta 1000 caracteres (code points)", nullable = true,
                maxLength = SavedRubricVersionEntity.DESCRIPTION_LENGTH)
        @CodePointLength(max = SavedRubricVersionEntity.DESCRIPTION_LENGTH,
                message = "library.penalty_set.description_too_long")
        String description,
        // OpenAPI 3.1 ignora nullable y el types de arraySchema: el null va en un @Schema aparte y el tope en @ArraySchema.
        @Schema(types = {"array", "null"}, description = "De 1 a 10 penalizaciones, en orden; los porcentajes suman "
                + "hasta 100")
        @ArraySchema(maxItems = RubricCriteriaRules.MAX_CRITERIA)
        List<SavedPenaltySetPenaltyRequest> penalties,
        @Schema(types = {"integer", "null"}, description = "DOC-02: version esperada, opcional y solo comprobada en PUT; "
                + "si difiere de la vigente bajo bloqueo, responde 409 library.version_stale")
        @JsonProperty("expected_version") Integer expectedVersion) {

    /**
     * Sin penalizaciones es una sola cosa: ausente o {@code null} quedan como lista vacia.
     *
     * @param penalties las penalizaciones recibidas
     */
    // PMD no ve que reasignar el parametro de un constructor compacto es lo que guarda el componente.
    @SuppressWarnings("PMD.UnusedAssignment")
    public SavedPenaltySetRequest {
        penalties = penalties == null ? List.of() : penalties;
    }

    /**
     * El mismo conjunto con la forma de una rubrica sin texto: la biblioteca guarda los dos tipos igual. Una
     * penalizacion {@code null} de la lista queda {@code null}; la validacion del conjunto ya la rechazo.
     *
     * @return el pedido como rubrica
     */
    public SavedRubricRequest asEntry() {
        return new SavedRubricRequest(name, description, null,
                penalties.stream().map(penalty -> penalty == null ? null : penalty.asEntry()).toList(),
                expectedVersion);
    }

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedPenaltySetRequest[penalties=" + penalties.size() + ", textos=omitidos]";
    }
}

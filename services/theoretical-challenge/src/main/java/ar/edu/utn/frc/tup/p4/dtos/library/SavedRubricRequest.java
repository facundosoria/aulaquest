package ar.edu.utn.frc.tup.p4.dtos.library;

import ar.edu.utn.frc.tup.p4.entities.SavedRubricVersionEntity;
import ar.edu.utn.frc.tup.p4.validation.SavedRubricCriteria;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;

import java.util.List;

/**
 * D24 T-R4 - Una rubrica para guardar en la biblioteca del curso: un texto, criterios, o las dos cosas. Sus
 * criterios siguen las reglas de la pregunta ({@code RubricCriteriaRules}): hasta 10, claves sin repetir y pesos
 * que suman 100. Sin criterios es una rubrica de solo texto y {@code general_instructions} es obligatoria.
 *
 * @param name                el nombre visible
 * @param description         para que sirve, o {@code null}
 * @param generalInstructions el texto de la rubrica; obligatorio si no hay criterios
 * @param criteria            los criterios, en orden; vacia (o {@code null}, que queda vacia) para una rubrica de
 *                            solo texto
 * @param expectedVersion     version esperada al editar, o null para conservar el comportamiento sin control de
 *                            version
 */
@SavedRubricCriteria
@Schema(description = "D24 T-R4: rubrica de la biblioteca del curso. Solo para docentes del curso")
public record SavedRubricRequest(
        @Schema(description = "Nombre visible, hasta 100 caracteres (code points)", example = "Rubrica de pilas",
                maxLength = SavedRubricVersionEntity.NAME_LENGTH)
        @NotBlank(message = "library.rubric.name_required")
        @CodePointLength(max = SavedRubricVersionEntity.NAME_LENGTH, message = "library.rubric.name_too_long")
        String name,
        @Schema(description = "Para que sirve, hasta 1000 caracteres (code points)", nullable = true,
                maxLength = SavedRubricVersionEntity.DESCRIPTION_LENGTH)
        @CodePointLength(max = SavedRubricVersionEntity.DESCRIPTION_LENGTH, message = "library.rubric.description_too_long")
        String description,
        @Schema(description = "Texto de la rubrica (grading_instructions de la pregunta), hasta 4000 caracteres. "
                + "Obligatorio si la rubrica no trae criterios (library.rubric.content_required); con criterios es "
                + "la instruccion general para todos", types = {"string", "null"})
        @JsonProperty("general_instructions") String generalInstructions,
        // OpenAPI 3.1 ignora nullable y el types de arraySchema: el null va en un @Schema aparte y el tope en @ArraySchema.
        @Schema(types = {"array", "null"}, description = "Hasta 10 criterios, en orden; los pesos suman 100. "
                + "Ausente, null o vacia: rubrica de solo texto")
        @ArraySchema(maxItems = RubricCriteriaRules.MAX_CRITERIA)
        List<SavedRubricCriterionRequest> criteria,
        @Schema(types = {"integer", "null"}, description = "DOC-02: version esperada, opcional y solo comprobada en PUT; "
                + "si difiere de la vigente bajo bloqueo, responde 409. Ausente conserva el comportamiento anterior")
        @JsonProperty("expected_version") Integer expectedVersion) {

    /**
     * Sin criterios es una sola cosa: ausente, {@code null} o vacia quedan como lista vacia, asi nadie mas
     * pregunta por {@code null}.
     *
     * @param criteria los criterios recibidos
     */
    // PMD no ve que reasignar el parametro de un constructor compacto es lo que guarda el componente.
    @SuppressWarnings("PMD.UnusedAssignment")
    public SavedRubricRequest {
        criteria = criteria == null ? List.of() : criteria;
    }

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedRubricRequest[criteria=" + criteria.size() + ", textos=omitidos]";
    }
}

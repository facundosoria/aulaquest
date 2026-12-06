package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/**
 * Contratos REST de la validación del roadmap (HU-64, T-64.2): si tiene
 * inicio y fin en cada unidad, si todo nodo tiene camino desde el inicio y si
 * conserva un nodo de recuperación de vida.
 */
public interface StructureValidationDtos {

    /**
     * Qué le falta o qué está mal en el roadmap.
     */
    @Schema(description = "Tipo de problema de la estructura")
    enum ProblemCode {

        /** El roadmap no tiene ningún nodo de recuperación de vida. */
        MISSING_RECOVERY("missing_recovery"),

        /** El nodo exige algo que ya nadie puede completar. */
        NODE_WITHOUT_PATH("node_without_path");

        /** Valor en el JSON de la API. */
        private final String wireValue;

        ProblemCode(String serializedValue) {
            wireValue = serializedValue;
        }

        /** @return el valor que viaja en el JSON */
        @JsonValue
        public String value() {
            return wireValue;
        }
    }

    /**
     * Un problema, con la unidad y, si es de un nodo, el nodo.
     *
     * @param code tipo de problema
     * @param sectionId unidad del problema; null en el que es de todo el roadmap
     * @param nodeId nodo sin camino; null en los de la unidad y del roadmap
     * @param name nombre del nodo, de la unidad o del roadmap, para mostrarlo
     */
    record StructureProblem(ProblemCode code, @JsonProperty("section_id") UUID sectionId,
                            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("node_id") UUID nodeId,
                            String name) {
    }

    /**
     * Resultado de validar un roadmap.
     *
     * @param roadmapId roadmap validado
     * @param valid true si no hay ningún problema
     * @param problems problemas: primero los de cada unidad y por orden, y al
     *        final los de todo el roadmap ({@code missing_recovery})
     */
    record StructureValidation(@JsonProperty("roadmap_id") UUID roadmapId, boolean valid,
                               List<StructureProblem> problems) {

        /**
         * Copia defensiva.
         */
        public StructureValidation {
            problems = List.copyOf(problems);
        }
    }
}

package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.stereotype.Component;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Owns the declarations and factory values of Roadmap dynamic parameters (#311). */
@Component
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class ParameterCatalog {

    /** Monotonic version of the complete declaration, including readiness. */
    public static final int CATALOG_VERSION = 1;
    /** Catalog aggregate and Kafka message key. */
    public static final String OWNER = "T10_ROADMAP";
    /** Maximum depth accepted when saving a rule. */
    public static final String MAX_DEPTH = "t10.rules.max_depth";
    /** Enrollment page size for one availability recalculation. */
    public static final String BATCH_SIZE = "t10.mandatory_availability.batch_size";
    /** Factory rule depth, also usable in binding annotations. */
    public static final String DEFAULT_DEPTH_TEXT = "5";
    /** Factory enrollment page size. */
    public static final int DEFAULT_BATCH_SIZE = 200;
    /** Complete, immutable snapshot; only parameters actually read by this version. */
    private static final List<Declaration> DECLARATIONS = List.of(
            new Declaration(MAX_DEPTH, "Profundidad máxima de reglas",
                    "Máximo de grupos anidados al guardar una regla; no modifica reglas ya guardadas.",
                    "SYSTEM", "INTEGER", Integer.parseInt(DEFAULT_DEPTH_TEXT), Map.of("min", 1, "max", 20), "READY"),
            new Declaration(BATCH_SIZE, "Tamaño del lote de disponibilidad",
                    "Matrículas por página del recálculo; los cambios se aplican en la siguiente ejecución.",
                    "SYSTEM", "INTEGER", DEFAULT_BATCH_SIZE, Map.of("min", 1, "max", 1000), "READY"));

    /** @return complete catalog snapshot */
    public List<Declaration> parameters() {
        return DECLARATIONS;
    }

    /** Finds an owned key without learning arbitrary keys from Kafka.
     * @param key requested parameter
     * @return known declaration, if any
     */
    public Optional<Declaration> declaration(String key) {
        return DECLARATIONS.stream().filter(parameter -> parameter.paramKey().equals(key)).findFirst();
    }

    /** One entry of the Backoffice catalog contract.
     * @param paramKey stable owned key
     * @param name Spanish display name
     * @param description Spanish description
     * @param parameterType SYSTEM for this delivery
     * @param valueType INTEGER for this delivery
     * @param defaultValue factory fallback
     * @param validationRules inclusive bounds
     * @param readiness READY only when the business reader is connected
     */
    public record Declaration(@JsonProperty("param_key") String paramKey, String name, String description,
                              @JsonProperty("parameter_type") String parameterType,
                              @JsonProperty("value_type") String valueType,
                              @JsonProperty("default_value") int defaultValue,
                              @JsonProperty("validation_rules") Map<String, Integer> validationRules,
                              String readiness) {
        /** Copies rules so callers cannot mutate the catalog. */
        public Declaration {
            validationRules = Map.copyOf(validationRules);
        }
    }

    /** Complete snapshot payload.
     * @param ownerMicroservice aggregate matching the Kafka key
     * @param catalogVersion increasing catalog version
     * @param parameters complete declaration list
     */
    public record Snapshot(@JsonProperty("owner_microservice") String ownerMicroservice,
                           @JsonProperty("catalog_version") int catalogVersion, List<Declaration> parameters) {
    }
}

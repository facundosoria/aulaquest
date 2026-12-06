package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Publishes as nullable the grading plan simulation response fields that are {@code null} when every item is
 * not applicable or a minimum is absent. OpenAPI 3.1 drops {@code @Schema(nullable = true)}, so the nullability
 * is expressed as the JSON Schema type union {@code [type, "null"]} on the generated schemas.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.LooseCoupling", "PMD.AtLeastOneConstructor"})
public final class SimulationNullabilityOpenApiCustomizer implements OpenApiCustomizer {

    /** JSON Schema name of the null type. */
    private static final String NULL = "null";

    /** Response schemas and the properties of each one that can be null. */
    private static final Map<String, Set<String>> NULLABLE = Map.of(
            "AssessmentEnvironmentResponse", Set.of("image_ref"),
            "GradingPlanSimulationCaseResult", Set.of("automatic_grade", "suggested_pass"),
            "GradingPlanSimulationItemOutcome", Set.of("score", "effective_weight", "contribution",
                    "exact_contribution", "minimum", "minimum_met"));

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void customise(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        Map<String, Schema> schemas = openApi.getComponents().getSchemas();
        NULLABLE.forEach((name, properties) -> {
            Schema<?> schema = schemas.get(name);
            if (schema == null || schema.getProperties() == null) {
                return;
            }
            for (String property : properties) {
                Schema<?> field = (Schema<?>) schema.getProperties().get(property);
                if (field != null && field.getType() != null) {
                    allowNull(field);
                }
            }
        });
    }

    private static void allowNull(Schema<?> field) {
        Set<String> types = new LinkedHashSet<>();
        types.add(field.getType());
        types.add(NULL);
        field.setType(null);
        field.setTypes(types);
    }
}

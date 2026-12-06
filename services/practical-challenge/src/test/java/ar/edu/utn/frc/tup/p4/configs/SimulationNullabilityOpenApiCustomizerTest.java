package ar.edu.utn.frc.tup.p4.configs;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.NumberSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;

import java.util.Set;

import org.junit.jupiter.api.Test;

class SimulationNullabilityOpenApiCustomizerTest {

    private final SimulationNullabilityOpenApiCustomizer customizer = new SimulationNullabilityOpenApiCustomizer();

    @Test
    void turnsTheOptionalSimulationFieldsIntoATypeUnionWithNull() {
        Schema<?> grade = new NumberSchema();
        Schema<?> weight = new NumberSchema();
        Schema<?> met = new BooleanSchema();
        OpenAPI api = new OpenAPI().components(new Components()
                .addSchemas("GradingPlanSimulationCaseResult", new ObjectSchema().addProperty("automatic_grade", grade))
                .addSchemas("GradingPlanSimulationItemOutcome",
                        new ObjectSchema().addProperty("weight", weight).addProperty("minimum_met", met)));

        customizer.customise(api);

        assertThat(grade.getTypes()).containsExactly("number", "null");
        assertThat(met.getTypes()).containsExactly("boolean", "null");
        assertThat(weight.getTypes()).as("a required field stays non-null").isEqualTo(Set.of("number"));
    }

    @Test
    void turnsTheEnvironmentImageIntoATypeUnionWithNull() {
        Schema<?> image = new Schema<>().type("string");
        OpenAPI api = new OpenAPI().components(new Components()
                .addSchemas("AssessmentEnvironmentResponse",
                        new ObjectSchema().addProperty("image_ref", image)));

        customizer.customise(api);

        assertThat(image.getTypes()).containsExactly("string", "null");
    }

    @Test
    void ignoresADocumentWithoutTheSimulationSchemas() {
        customizer.customise(new OpenAPI());
        customizer.customise(new OpenAPI().components(new Components()));
        assertThat(true).isTrue();
    }
}

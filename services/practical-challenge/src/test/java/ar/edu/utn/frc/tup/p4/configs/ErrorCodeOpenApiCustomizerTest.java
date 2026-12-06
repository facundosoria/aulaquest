package ar.edu.utn.frc.tup.p4.configs;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;

import java.util.List;

import org.junit.jupiter.api.Test;

class ErrorCodeOpenApiCustomizerTest {

    private final ErrorCodeOpenApiCustomizer customizer = new ErrorCodeOpenApiCustomizer();

    private static ObjectSchema withCode() {
        return (ObjectSchema) new ObjectSchema().addProperty("code", new StringSchema());
    }

    private static List<String> enumOf(OpenAPI api, String schema) {
        return ((StringSchema) api.getComponents().getSchemas().get(schema).getProperties().get("code")).getEnum();
    }

    @Test
    void scopesTheEnumOfEachCodeFieldToTheCodesItCanCarry() {
        OpenAPI api = new OpenAPI().components(new Components()
                .addSchemas("ErrorApi", withCode()).addSchemas("ErrorFieldApi", withCode())
                .addSchemas("FeedbackItem", withCode()).addSchemas("Other", withCode()));

        customizer.customise(api);

        List<String> feedback = enumOf(api, "FeedbackItem");
        List<String> field = enumOf(api, "ErrorFieldApi");
        List<String> http = enumOf(api, "ErrorApi");
        assertThat(feedback).hasSize(16).allMatch(code -> code.startsWith("PRACTICAL_FEEDBACK_"));
        assertThat(field).hasSize(7).allMatch(code -> code.startsWith("VALIDATION_")).doesNotContain("VALIDATION_ERROR");
        assertThat(http).contains("VALIDATION_ERROR", "INTERNAL_ERROR")
                .doesNotContainAnyElementsOf(feedback).doesNotContainAnyElementsOf(field);
        assertThat(http.size() + field.size() + feedback.size()).isEqualTo(PracticalErrorCode.values().length);
        assertThat(api.getComponents().getSchemas().get("Other").getProperties().get("code")).isInstanceOf(StringSchema.class);
        assertThat(enumOf(api, "Other")).isNull();
    }

    @Test
    void toleratesMissingComponentsAndSchemasWithoutCode() {
        customizer.customise(new OpenAPI());
        OpenAPI api = new OpenAPI().components(new Components().addSchemas("ErrorApi", new ObjectSchema()));

        customizer.customise(api);

        assertThat(api.getComponents().getSchemas().get("ErrorApi").getProperties()).isNull();
    }
}

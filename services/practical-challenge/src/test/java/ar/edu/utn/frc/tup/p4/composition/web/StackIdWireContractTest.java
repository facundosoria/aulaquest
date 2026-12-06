package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The wire members added for the web stack are snake_case, and the camelCase spelling is not a member. */
class StackIdWireContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void theInitialPreviewRequestReadsStackIdAndIgnoresItsCamelCaseSpelling() throws Exception {
        InitialCompositionRequest snake = JSON.readValue("{\"expected_refs\": [], \"stack_id\": \"spring-boot\"}",
                InitialCompositionRequest.class);
        InitialCompositionRequest camel = JSON.configure(
                com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .readValue("{\"expected_refs\": [], \"stackId\": \"spring-boot\"}", InitialCompositionRequest.class);

        assertThat(snake.stackId()).isEqualTo("spring-boot");
        assertThat(camel.stackId()).isNull();
    }

    @Test
    void theInitialPreviewRequestReadsIncludeExamplesAndIgnoresItsCamelCaseSpelling() throws Exception {
        InitialCompositionRequest snake = JSON.readValue(
                "{\"expected_refs\": [], \"include_examples\": true}", InitialCompositionRequest.class);
        InitialCompositionRequest absent = JSON.readValue("{\"expected_refs\": []}", InitialCompositionRequest.class);
        InitialCompositionRequest camel = new ObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .readValue("{\"expected_refs\": [], \"includeExamples\": true}", InitialCompositionRequest.class);

        assertThat(snake.includeExamples()).isTrue();
        assertThat(absent.includeExamples()).isFalse();
        assertThat(camel.includeExamples()).isFalse();
    }

    @Test
    void theScaffoldPreviewRequestReadsIncludeExamplesAndIgnoresItsCamelCaseSpelling() throws Exception {
        ScaffoldPreviewRequest snake = JSON.readValue("{\"expected_refs\": [], \"include_examples\": true}",
                ScaffoldPreviewRequest.class);
        ScaffoldPreviewRequest absent = JSON.readValue("{\"expected_refs\": []}", ScaffoldPreviewRequest.class);
        ScaffoldPreviewRequest camel = new ObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .readValue("{\"expected_refs\": [], \"includeExamples\": true}", ScaffoldPreviewRequest.class);

        assertThat(snake.includeExamples()).isTrue();
        assertThat(absent.includeExamples()).isFalse();
        assertThat(camel.includeExamples()).isFalse();
    }

    @Test
    void theScaffoldPreviewRequestReadsStackIdAndIgnoresItsCamelCaseSpelling() throws Exception {
        ScaffoldPreviewRequest snake = JSON.readValue(
                "{\"expected_refs\": [], \"stack_id\": \"spring-boot\"}", ScaffoldPreviewRequest.class);
        ScaffoldPreviewRequest absent = JSON.readValue("{\"expected_refs\": []}", ScaffoldPreviewRequest.class);
        ScaffoldPreviewRequest camel = new ObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .readValue("{\"expected_refs\": [], \"stackId\": \"spring-boot\"}", ScaffoldPreviewRequest.class);

        assertThat(snake.stackId()).isEqualTo("spring-boot");
        assertThat(absent.stackId()).isNull();
        assertThat(camel.stackId()).isNull();
    }

    @Test
    void theComponentWritesStackIdInSnakeCaseAndOmitsItWhenAbsent() throws Exception {
        Component stacked = new Component("api", "java", "java", null, null, ".", List.of(), List.of(), List.of(),
                "spring-boot", null);
        Component plain = new Component("api", "java", "java", null, null, ".", List.of(), List.of(), List.of(), null, null);

        assertThat(JSON.writeValueAsString(stacked)).contains("\"stack_id\":\"spring-boot\"")
                .doesNotContain("stackId");
        assertThat(JSON.writeValueAsString(plain)).doesNotContain("stack_id").doesNotContain("stackId");
    }
}

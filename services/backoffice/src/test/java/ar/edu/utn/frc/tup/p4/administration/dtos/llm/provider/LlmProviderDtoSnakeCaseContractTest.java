package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract tests enforcing the snake_case HTTP wire convention across all
 * LLM provider DTOs (snake-case-wire-java skill).
 */
@Tag("unit")
@DisplayName("LlmProviderDtoSnakeCaseContractTest")
class LlmProviderDtoSnakeCaseContractTest {

    private static final List<Class<?>> DTO_CLASSES = List.of(
            ProviderSummaryDto.class,
            ProviderCredentialSummaryDto.class,
            CreateProviderCredentialRequestDto.class,
            DiscoveredModelDto.class,
            TestModelRequestDto.class,
            TestModelResponseDto.class
    );

    @Test
    @DisplayName("Every multi-word field in provider DTOs declares its snake_case wire name")
    void every_multi_word_field_declares_snake_case_wire_name() {
        List<String> violations = new ArrayList<>();
        int fieldsChecked = 0;

        for (Class<?> clazz : DTO_CLASSES) {
            for (Field field : clazz.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                String name = field.getName();
                String expected = toSnakeCase(name);
                if (expected.equals(name)) {
                    continue;
                }
                fieldsChecked++;
                JsonProperty annotation = field.getAnnotation(JsonProperty.class);
                if (annotation == null || !expected.equals(annotation.value())) {
                    violations.add(clazz.getSimpleName() + "." + name
                            + " -> expected @JsonProperty(\"" + expected + "\")");
                }
            }
        }

        assertThat(fieldsChecked).as("multi-word fields checked").isGreaterThanOrEqualTo(8);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("DTOs serialize to snake_case wire format and omit camelCase")
    void dtos_serialize_to_snake_case_wire_format() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());

        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-10-04T22:00:00Z");

        ProviderSummaryDto summary = ProviderSummaryDto.builder()
                .providerKey("anthropic")
                .displayName("Anthropic")
                .status("ACTIVE")
                .build();
        String summaryJson = mapper.writeValueAsString(summary);
        assertThat(summaryJson).contains("\"provider_key\":\"anthropic\"")
                .contains("\"display_name\":\"Anthropic\"")
                .doesNotContain("providerKey")
                .doesNotContain("displayName");

        ProviderCredentialSummaryDto cred = ProviderCredentialSummaryDto.builder()
                .credentialId(id)
                .providerKey("anthropic")
                .displayName("Prod Claude")
                .status("ACTIVE")
                .createdAt(now)
                .build();
        String credJson = mapper.writeValueAsString(cred);
        assertThat(credJson).contains("\"credential_id\":")
                .contains("\"provider_key\":")
                .contains("\"display_name\":")
                .contains("\"created_at\":")
                .doesNotContain("credentialId")
                .doesNotContain("providerKey");

        CreateProviderCredentialRequestDto createReq = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("OpenAI")
                .configuration(Map.of("org", "my-org"))
                .secrets(Map.of("apiKey", "sk-123"))
                .build();
        String createJson = mapper.writeValueAsString(createReq);
        assertThat(createJson).contains("\"provider_key\":\"openai\"")
                .contains("\"display_name\":\"OpenAI\"")
                .doesNotContain("providerKey")
                .doesNotContain("displayName");

        DiscoveredModelDto model = DiscoveredModelDto.builder()
                .modelId("gpt-4o")
                .name("GPT 4o")
                .contextWindow(128000)
                .build();
        String modelJson = mapper.writeValueAsString(model);
        assertThat(modelJson).contains("\"model_id\":\"gpt-4o\"")
                .contains("\"context_window\":128000")
                .doesNotContain("modelId")
                .doesNotContain("contextWindow");

        TestModelRequestDto testReq = TestModelRequestDto.builder()
                .modelId("gpt-4o")
                .slot(1)
                .build();
        String testReqJson = mapper.writeValueAsString(testReq);
        assertThat(testReqJson).contains("\"model_id\":\"gpt-4o\"")
                .doesNotContain("modelId");

        TestModelResponseDto testResp = TestModelResponseDto.builder()
                .modelId("gpt-4o")
                .success(true)
                .message("OK")
                .latencyMs(120L)
                .build();
        String testRespJson = mapper.writeValueAsString(testResp);
        assertThat(testRespJson).contains("\"model_id\":\"gpt-4o\"")
                .contains("\"latency_ms\":120")
                .doesNotContain("modelId")
                .doesNotContain("latencyMs");
    }

    @Test
    @DisplayName("DTOs deserialize from both snake_case and camelCase payloads")
    void dtos_deserialize_from_snake_and_camel_case() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());

        // ProviderSummaryDto
        ProviderSummaryDto snakeSummary = mapper.readValue(
                "{\"provider_key\":\"anthropic\",\"display_name\":\"Anthropic\",\"status\":\"ACTIVE\"}",
                ProviderSummaryDto.class);
        assertThat(snakeSummary.getProviderKey()).isEqualTo("anthropic");
        assertThat(snakeSummary.getDisplayName()).isEqualTo("Anthropic");

        ProviderSummaryDto camelSummary = mapper.readValue(
                "{\"providerKey\":\"anthropic\",\"displayName\":\"Anthropic\",\"status\":\"ACTIVE\"}",
                ProviderSummaryDto.class);
        assertThat(camelSummary.getProviderKey()).isEqualTo("anthropic");
        assertThat(camelSummary.getDisplayName()).isEqualTo("Anthropic");

        // ProviderCredentialSummaryDto
        ProviderCredentialSummaryDto snakeCred = mapper.readValue(
                "{\"credential_id\":\"9b1e2c3a-0000-4000-8000-000000000020\","
                        + "\"provider_key\":\"openai\",\"display_name\":\"Prod\","
                        + "\"status\":\"ACTIVE\",\"created_at\":\"2026-10-04T22:00:00Z\"}",
                ProviderCredentialSummaryDto.class);
        assertThat(snakeCred.getCredentialId()).isEqualTo(UUID.fromString("9b1e2c3a-0000-4000-8000-000000000020"));
        assertThat(snakeCred.getProviderKey()).isEqualTo("openai");

        ProviderCredentialSummaryDto camelCred = mapper.readValue(
                "{\"credentialId\":\"9b1e2c3a-0000-4000-8000-000000000020\","
                        + "\"providerKey\":\"openai\",\"displayName\":\"Prod\","
                        + "\"status\":\"ACTIVE\",\"createdAt\":\"2026-10-04T22:00:00Z\"}",
                ProviderCredentialSummaryDto.class);
        assertThat(camelCred.getCredentialId()).isEqualTo(UUID.fromString("9b1e2c3a-0000-4000-8000-000000000020"));
        assertThat(camelCred.getProviderKey()).isEqualTo("openai");

        // TestModelResponseDto
        TestModelResponseDto snakeTest = mapper.readValue(
                "{\"model_id\":\"gpt-4o\",\"success\":true,\"message\":\"OK\",\"latency_ms\":150}",
                TestModelResponseDto.class);
        assertThat(snakeTest.getModelId()).isEqualTo("gpt-4o");
        assertThat(snakeTest.getLatencyMs()).isEqualTo(150L);

        TestModelResponseDto camelTest = mapper.readValue(
                "{\"modelId\":\"gpt-4o\",\"success\":true,\"message\":\"OK\",\"latencyMs\":150}",
                TestModelResponseDto.class);
        assertThat(camelTest.getModelId()).isEqualTo("gpt-4o");
        assertThat(camelTest.getLatencyMs()).isEqualTo(150L);
    }

    private static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}

package ar.edu.utn.frc.tup.p4.administration.dtos.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("ParameterDefinitionCreatedPayloadDto wire contract (S3-04)")
class ParameterDefinitionCreatedPayloadDtoTest {

    private static final String FIXTURE = "/fixtures/parameter-definition-created-domain-event.json";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("serialization should match the payload of the published domain event fixture")
    void serialize_fixtureValues_matchesFixturePayload() throws IOException {
        // GIVEN
        JsonNode expectedPayload;
        try (InputStream fixture = getClass().getResourceAsStream(FIXTURE)) {
            assertNotNull(fixture);
            expectedPayload = objectMapper.readTree(fixture).get("payload");
        }
        ParameterDefinitionCreatedPayloadDto payload = ParameterDefinitionCreatedPayloadDto.builder()
                .paramKey("t10.unit.characters_limit")
                .name("Límite de caracteres por unidad")
                .description("Cantidad máxima de caracteres permitidos en el enunciado de la unidad didáctica")
                .ownerMicroservice("T10_ROADMAP")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .validationRules(Map.of("min", 1, "max", 500))
                .defaultValue(250)
                .status("ACTIVE")
                .version(1)
                .createdAt("2026-10-16T12:00:00Z")
                .createdBy("user-admin-123")
                .build();

        // WHEN
        JsonNode actual = objectMapper.valueToTree(payload);

        // THEN
        assertEquals(expectedPayload, actual);
    }

    @Test
    @DisplayName("serialization should keep null validation_rules as an explicit JSON null")
    void serialize_withoutValidationRules_keepsExplicitNull() {
        // GIVEN
        ParameterDefinitionCreatedPayloadDto payload = ParameterDefinitionCreatedPayloadDto.builder()
                .paramKey("t10.flag")
                .build();

        // WHEN
        JsonNode actual = objectMapper.valueToTree(payload);

        // THEN
        assertTrue(actual.has("validation_rules"));
        assertTrue(actual.get("validation_rules").isNull());
    }
}

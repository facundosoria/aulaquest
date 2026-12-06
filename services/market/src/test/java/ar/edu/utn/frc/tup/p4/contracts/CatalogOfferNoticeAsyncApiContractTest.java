package ar.edu.utn.frc.tup.p4.contracts;

import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MKT-001: the two catalog offer notices declared in
 * {@code market-asyncapi.yaml} match what {@link CatalogOfferNoticePayloadDto}
 * serializes, use the shared envelope and the {@code course_id} key, and carry
 * no recipient list (DEC-018: the consumer resolves the course's students).
 */
@DisplayName("AsyncAPI contract: catalog offer notices match CatalogOfferNoticePayloadDto")
class CatalogOfferNoticeAsyncApiContractTest {

    private static final Map<String, String> MESSAGES = Map.of(
            "CATALOG_OFFER_PUBLISHED", "CatalogOfferPublished",
            "CATALOG_OFFER_REACTIVATED", "CatalogOfferReactivated");

    private static JsonNode root;
    private static ObjectMapper json;

    @BeforeAll
    static void load() throws IOException {
        root = new YAMLMapper().readTree(Paths.get("docs", "async_doc", "market-asyncapi.yaml").toFile());
        json = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CATALOG_OFFER_PUBLISHED", "CATALOG_OFFER_REACTIVATED"})
    @DisplayName("Cada aviso: mensaje, canal, operación, clave course_id, estado acordado y ejemplo")
    void everyNoticeIsDeclaredOnMarketEvents(String type) {
        String key = MESSAGES.get(type);
        JsonNode message = root.path("components").path("messages").path(key);
        assertThat(message.path("name").asText()).isEqualTo(type);
        assertThat(message.path("x-contract-status").asText()).isEqualTo("AGREED");
        assertThat(message.path("bindings").path("kafka").path("key").path("description").asText())
                .contains("course_id");
        String channelKey = Character.toLowerCase(key.charAt(0)) + key.substring(1);
        assertThat(root.path("channels").path("marketEvents").path("messages").path(channelKey).path("$ref")
                .asText()).isEqualTo("#/components/messages/" + key);
        Set<String> operationRefs = new HashSet<>();
        root.path("operations").path("sendMarketEvents").path("messages")
                .forEach(ref -> operationRefs.add(ref.path("$ref").asText()));
        assertThat(operationRefs).contains("#/channels/marketEvents/messages/" + channelKey);
        JsonNode example = message.path("examples").get(0).path("payload");
        assertThat(example.path("event_type").asText()).isEqualTo(type);
        assertThat(example.path("event_version").asInt()).isEqualTo(1);
        assertThat(example.path("producer").asText()).isEqualTo("market-service");
        assertThat(UUID.fromString(example.path("payload").path("course_id").asText())).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CATALOG_OFFER_PUBLISHED", "CATALOG_OFFER_REACTIVATED"})
    @DisplayName("Cada aviso: el schema del payload tiene exactamente las claves que serializa el DTO")
    void payloadSchemaMatchesTheSerializedDto(String type) throws Exception {
        MarketAsyncApiContractTest.ResolvedSchema payload = payloadSchema(type);

        JsonNode serialized = json.readTree(json.writeValueAsString(sample()));
        Set<String> keys = new HashSet<>();
        serialized.fieldNames().forEachRemaining(keys::add);

        assertThat(payload.getProperties().keySet()).isEqualTo(keys);
        assertThat(payload.getRequired()).isEqualTo(keys);
        assertThat(keys).doesNotContain("recipient_user_ids", "student_user_ids", "stock");
    }

    @Test
    @DisplayName("El schema declara course_id como UUID, el formato que exige el consumidor")
    void courseIdIsDeclaredAsUuid() {
        JsonNode courseId = payloadSchema("CATALOG_OFFER_PUBLISHED").getProperties().get("course_id");
        assertThat(courseId.path("type").asText()).isEqualTo("string");
        assertThat(courseId.path("format").asText()).isEqualTo("uuid");
    }

    @Test
    @DisplayName("El enum item_type del schema coincide con ItemType")
    void itemTypeEnumMatchesJava() {
        MarketAsyncApiContractTest.ResolvedSchema payload = payloadSchema("CATALOG_OFFER_PUBLISHED");
        Set<String> values = new HashSet<>();
        payload.getProperties().get("item_type").path("enum").forEach(value -> values.add(value.asText()));
        assertThat(values).isEqualTo(Arrays.stream(ItemType.values()).map(Enum::name).collect(Collectors.toSet()));
    }

    private static MarketAsyncApiContractTest.ResolvedSchema payloadSchema(String type) {
        JsonNode message = root.path("components").path("messages").path(MESSAGES.get(type));
        MarketAsyncApiContractTest.ResolvedSchema envelope =
                MarketAsyncApiContractTest.resolveSchema(root, message.path("payload"));
        assertThat(envelope.getRequired()).containsExactlyInAnyOrder(
                "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id", "payload");
        Set<String> eventTypes = new HashSet<>();
        envelope.getProperties().get("event_type").path("enum").forEach(value -> eventTypes.add(value.asText()));
        assertThat(eventTypes).containsExactly(type);
        return MarketAsyncApiContractTest.resolveSchema(root, envelope.getProperties().get("payload"));
    }

    private static CatalogOfferNoticePayloadDto sample() {
        return new CatalogOfferNoticePayloadDto("42", "3f6b2c1a-8d4e-4f7a-9b2c-5e1d0a7c9f42", "tpl-shield",
                "Escudo Protector",
                ItemType.SHIELD, 150, Instant.parse("2026-11-03T12:00:00Z"));
    }
}

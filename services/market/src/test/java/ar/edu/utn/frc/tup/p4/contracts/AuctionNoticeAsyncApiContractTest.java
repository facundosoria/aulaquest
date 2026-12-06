package ar.edu.utn.frc.tup.p4.contracts;

import ar.edu.utn.frc.tup.p4.dtos.events.AuctionNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionClosedOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-8395 / Task-11471: the four auction notices declared in
 * {@code market-asyncapi.yaml} match what {@link AuctionNoticePayloadDto}
 * serializes for each type, use the shared envelope and the {@code course_id}
 * key, and stay marked as pending agreement with Notificaciones.
 */
@DisplayName("AsyncAPI contract: auction notices match AuctionNoticePayloadDto")
class AuctionNoticeAsyncApiContractTest {

    private static final UUID AUCTION = UUID.fromString("7d3c5c4e-8a3b-4c1f-9a51-0f4f3b8d2a10");
    private static final Instant STARTS = Instant.parse("2026-10-24T12:00:00Z");
    private static final Instant ENDS = Instant.parse("2026-10-24T14:00:00Z");

    private static final Map<AuctionNoticeType, String> MESSAGES = Map.of(
            AuctionNoticeType.AUCTION_OPENED, "AuctionOpened",
            AuctionNoticeType.AUCTION_OUTBID, "AuctionOutbid",
            AuctionNoticeType.AUCTION_CLOSED, "AuctionClosed",
            AuctionNoticeType.AUCTION_CANCELLED, "AuctionCancelled");

    private static JsonNode root;
    private static ObjectMapper json;

    @BeforeAll
    static void load() throws IOException {
        root = new YAMLMapper().readTree(Paths.get("docs", "async_doc", "market-asyncapi.yaml").toFile());
        json = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @ParameterizedTest
    @EnumSource(AuctionNoticeType.class)
    @DisplayName("Cada aviso: mensaje, canal, clave course_id, estado pendiente de acuerdo y ejemplo")
    void everyNoticeIsDeclaredOnMarketEvents(AuctionNoticeType type) {
        String key = MESSAGES.get(type);
        JsonNode message = root.path("components").path("messages").path(key);
        assertThat(message.path("name").asText()).isEqualTo(type.name());
        assertThat(message.path("x-contract-status").asText()).isEqualTo("PROPOSED_PENDING_AGREEMENT");
        assertThat(message.path("bindings").path("kafka").path("key").path("description").asText())
                .contains("course_id");
        String channelKey = Character.toLowerCase(key.charAt(0)) + key.substring(1);
        assertThat(root.path("channels").path("marketEvents").path("messages").path(channelKey).path("$ref")
                .asText()).isEqualTo("#/components/messages/" + key);
        JsonNode example = message.path("examples").get(0).path("payload");
        assertThat(example.path("event_type").asText()).isEqualTo(type.name());
        assertThat(example.path("event_version").asInt()).isEqualTo(1);
        assertThat(example.path("producer").asText()).isEqualTo("market-service");
        assertThat(UUID.fromString(example.path("event_id").asText()).version()).isEqualTo(3);
    }

    @ParameterizedTest
    @EnumSource(AuctionNoticeType.class)
    @DisplayName("Cada aviso: el schema del payload tiene exactamente las claves que serializa el DTO")
    void payloadSchemaMatchesTheSerializedDto(AuctionNoticeType type) throws Exception {
        JsonNode message = root.path("components").path("messages").path(MESSAGES.get(type));
        MarketAsyncApiContractTest.ResolvedSchema envelope =
                MarketAsyncApiContractTest.resolveSchema(root, message.path("payload"));
        assertThat(envelope.getRequired()).containsExactlyInAnyOrder(
                "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id", "payload");
        assertThat(enumOf(envelope.getProperties().get("event_type"))).containsExactly(type.name());
        MarketAsyncApiContractTest.ResolvedSchema payload =
                MarketAsyncApiContractTest.resolveSchema(root, envelope.getProperties().get("payload"));

        JsonNode serialized = json.readTree(json.writeValueAsString(sample(type)));
        Set<String> keys = new HashSet<>();
        serialized.fieldNames().forEachRemaining(keys::add);

        assertThat(payload.getProperties().keySet()).isEqualTo(keys);
        assertThat(keys).doesNotContain("amount", "final_amount", "best_amount", "top_amount", "hold_id",
                "revision_id", "bid_id", "leader_user_id");
        assertThat(payload.getProperties().get("auction_id").path("format").asText()).isEqualTo("uuid");
        assertThat(payload.getProperties().get("recipient_user_ids").path("type").asText()).isEqualTo("array");
        Set<String> required = new HashSet<>(keys);
        required.remove("winner_user_id");
        assertThat(payload.getRequired()).isEqualTo(required);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionNoticeType.class, names = {"AUCTION_OPENED", "AUCTION_CLOSED", "AUCTION_CANCELLED"})
    @DisplayName("Los enums del schema coinciden con los enums Java")
    void enumsMatchJava(AuctionNoticeType type) {
        JsonNode message = root.path("components").path("messages").path(MESSAGES.get(type));
        MarketAsyncApiContractTest.ResolvedSchema envelope =
                MarketAsyncApiContractTest.resolveSchema(root, message.path("payload"));
        MarketAsyncApiContractTest.ResolvedSchema payload =
                MarketAsyncApiContractTest.resolveSchema(root, envelope.getProperties().get("payload"));
        switch (type) {
            case AUCTION_OPENED -> assertThat(enumOf(payload.getProperties().get("mode")))
                    .isEqualTo(names(AuctionMode.values()));
            case AUCTION_CLOSED -> assertThat(enumOf(payload.getProperties().get("outcome")))
                    .isEqualTo(names(AuctionClosedOutcome.values()));
            default -> assertThat(enumOf(payload.getProperties().get("cancel_cause")))
                    .isEqualTo(names(AuctionCancelCause.values()));
        }
    }

    private static AuctionNoticePayloadDto sample(AuctionNoticeType type) {
        AuctionNoticePayloadDto.AuctionNoticePayloadDtoBuilder builder = AuctionNoticePayloadDto.builder()
                .auctionId(AUCTION).courseId("COURSE_PROG4_2026").itemName("Escudo Protector")
                .recipientUserIds(List.of("student-01"));
        return switch (type) {
            case AUCTION_OPENED -> builder.mode(AuctionMode.VISIBLE).startsAt(STARTS).endsAt(ENDS).build();
            case AUCTION_OUTBID -> builder.endsAt(ENDS).build();
            case AUCTION_CLOSED -> builder.outcome(AuctionClosedOutcome.SOLD).winnerUserId("student-01").build();
            case AUCTION_CANCELLED -> builder.cancelCause(AuctionCancelCause.STAFF).build();
        };
    }

    private static Set<String> enumOf(JsonNode property) {
        Set<String> values = new HashSet<>();
        property.path("enum").forEach(value -> values.add(value.asText()));
        return values;
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toSet());
    }
}

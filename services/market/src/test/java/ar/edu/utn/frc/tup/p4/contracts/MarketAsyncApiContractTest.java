package ar.edu.utn.frc.tup.p4.contracts;

import ar.edu.utn.frc.tup.p4.configs.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.GoalNotificationPayloadDto;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract verification test ensuring that {@code docs/async_doc/market-asyncapi.yaml}
 * remains strictly synchronized with the Java domain wire contracts
 * ({@link EventEnvelope}, {@link GoalNotificationPayloadDto}) (US-9479 T04 / Task-9562).
 */
@DisplayName("AsyncAPI contract: market-asyncapi.yaml matches domain DTOs and delivery guarantees")
class MarketAsyncApiContractTest {

    private static final Path YAML_PATH = Paths.get("docs", "async_doc", "market-asyncapi.yaml");
    private static final UUID GOAL_REF = UUID.fromString("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");
    private static final Instant CLOSES_AT = Instant.parse("2026-11-01T23:59:59Z");

    private static JsonNode asyncApiRoot;
    private static ObjectMapper jsonMapper;

    @BeforeAll
    static void setUp() throws IOException {
        File file = YAML_PATH.toFile();
        assertThat(file).as("AsyncAPI document must exist at docs/async_doc/market-asyncapi.yaml").exists();

        YAMLMapper yamlMapper = new YAMLMapper();
        asyncApiRoot = yamlMapper.readTree(file);

        jsonMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Test
    @DisplayName("AsyncAPI specification adheres to version 3.0.0 and documents delivery guarantees")
    void specificationVersionAndDeliveryGuaranteesAreDocumented() {
        assertThat(asyncApiRoot.path("asyncapi").asText()).isEqualTo("3.0.0");
        assertThat(asyncApiRoot.path("info").path("title").asText()).contains("Mercado Events API");

        String description = asyncApiRoot.path("info").path("description").asText();
        assertThat(description)
                .contains("Garantías de Entrega")
                .contains("Captura Transaccional de Intención")
                .contains("Despacho Asíncrono")
                .contains("Consistencia de Destinatarios")
                .contains("Reintentos y Manejo de Envenenamiento")
                .contains("Garantía At-Least-Once y Deduplicación Obligatoria")
                .contains("Sin Garantía de Orden en Transiciones de Negocio")
                .contains("event_id")
                .contains("course_id");
    }

    @Test
    @DisplayName("Channel marketEvents and send operation are documented with Kafka bindings")
    void channelAndOperationDefinitionsMatchContract() {
        JsonNode channel = asyncApiRoot.path("channels").path("marketEvents");
        assertThat(channel.isMissingNode()).isFalse();
        assertThat(channel.path("address").asText()).isEqualTo("market.events");
        assertThat(channel.path("bindings").path("kafka").path("topic").asText()).isEqualTo("market.events");

        JsonNode operation = asyncApiRoot.path("operations").path("sendMarketEvents");
        assertThat(operation.isMissingNode()).isFalse();
        assertThat(operation.path("action").asText()).isEqualTo("send");
        assertThat(operation.path("channel").path("$ref").asText()).isEqualTo("#/channels/marketEvents");
    }

    @Test
    @DisplayName("All five collective goal event messages are declared with Kafka course_id key and snake_case examples")
    void allFiveMessagesAreDocumentedWithKafkaKeyAndExamples() {
        JsonNode messages = asyncApiRoot.path("components").path("messages");

        String[] expectedMessageKeys = {
                "CollectiveGoalPublished",
                "CollectiveGoalClosingSoon",
                "CollectiveGoalFunded",
                "CollectiveGoalFailed",
                "CollectiveGoalCancelled"
        };

        GoalNotificationType[] expectedTypes = {
                GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED,
                GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON,
                GoalNotificationType.COLLECTIVE_GOAL_FUNDED,
                GoalNotificationType.COLLECTIVE_GOAL_FAILED,
                GoalNotificationType.COLLECTIVE_GOAL_CANCELLED
        };

        for (int i = 0; i < expectedMessageKeys.length; i++) {
            JsonNode msg = messages.path(expectedMessageKeys[i]);
            assertThat(msg.isMissingNode()).as("Message " + expectedMessageKeys[i] + " must exist").isFalse();
            assertThat(msg.path("name").asText()).isEqualTo(expectedTypes[i].name());
            assertThat(msg.path("description").asText()).isNotEmpty();
            assertThat(msg.path("bindings").path("kafka").path("key").path("type").asText()).isEqualTo("string");

            JsonNode examples = msg.path("examples");
            assertThat(examples.isArray() && !examples.isEmpty())
                    .as("Message " + expectedMessageKeys[i] + " must have examples").isTrue();

            JsonNode samplePayload = examples.get(0).path("payload");
            assertThat(samplePayload.path("event_type").asText()).isEqualTo(expectedTypes[i].name());
            assertThat(samplePayload.path("producer").asText()).isEqualTo("market-service");
            assertThat(samplePayload.path("event_version").asInt()).isEqualTo(1);
            assertThat(samplePayload.path("payload").path("course_id").asText()).isNotEmpty();
        }
    }

    @Test
    @DisplayName("Canonical EventEnvelope schema matches Java EventEnvelope record properties and constraints")
    void eventEnvelopeSchemaMatchesRecordProperties() throws Exception {
        JsonNode envelopeNode = asyncApiRoot.path("components").path("schemas").path("EventEnvelope");
        assertThat(envelopeNode.isMissingNode()).isFalse();

        ResolvedSchema envelopeSchema = resolveSchema(asyncApiRoot, envelopeNode);
        Set<String> expectedEnvelopeFields = Set.of(
                "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
                "payload");

        assertThat(envelopeSchema.getRequired()).as("Envelope required fields")
                .isEqualTo(expectedEnvelopeFields);
        assertThat(envelopeSchema.getProperties().keySet()).as("Envelope properties")
                .isEqualTo(expectedEnvelopeFields);

        // Validate types and constraints
        assertThat(envelopeSchema.getProperties().get("event_id").path("type").asText()).isEqualTo("string");
        assertThat(envelopeSchema.getProperties().get("event_id").path("format").asText()).isEqualTo("uuid");
        assertThat(envelopeSchema.getProperties().get("event_type").path("type").asText()).isEqualTo("string");
        assertThat(envelopeSchema.getProperties().get("event_version").path("type").asText()).isEqualTo("integer");
        assertThat(envelopeSchema.getProperties().get("event_version").path("minimum").asInt()).isEqualTo(1);
        assertThat(envelopeSchema.getProperties().get("timestamp").path("type").asText()).isEqualTo("string");
        assertThat(envelopeSchema.getProperties().get("timestamp").path("format").asText()).isEqualTo("date-time");
        assertThat(envelopeSchema.getProperties().get("producer").path("type").asText()).isEqualTo("string");

        // Validate against serialized Java EventEnvelope
        GoalNotificationPayloadDto payload = createBasePayloadBuilder().build();
        EventEnvelope<GoalNotificationPayloadDto> envelope = EventEnvelope.of(
                GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name(), "market-service", payload, Instant.now())
                .withOrganization(java.util.UUID.fromString("6f1d9c2e-4b7a-4f3e-9d21-5a8c0b7e1f34"));

        String json = jsonMapper.writeValueAsString(envelope);
        JsonNode jsonNode = jsonMapper.readTree(json);
        Set<String> jsonKeys = getFieldNames(jsonNode);

        assertThat(jsonKeys).as("Serialized EventEnvelope JSON keys").isEqualTo(expectedEnvelopeFields);
    }

    @Test
    @DisplayName("All five concrete envelopes inherit EventEnvelope constraints via allOf composition")
    void allFiveConcreteEnvelopesInheritEventEnvelopeConstraints() {
        String[] concreteEnvelopeNames = {
                "EventEnvelopeGoalPublished",
                "EventEnvelopeGoalClosingSoon",
                "EventEnvelopeGoalFunded",
                "EventEnvelopeGoalFailed",
                "EventEnvelopeGoalCancelled"
        };

        for (String envelopeName : concreteEnvelopeNames) {
            JsonNode rawNode = asyncApiRoot.path("components").path("schemas").path(envelopeName);
            assertThat(rawNode.isMissingNode()).as("Envelope schema %s must exist", envelopeName).isFalse();
            assertThat(rawNode.has("allOf")).as("Envelope %s must use allOf composition", envelopeName).isTrue();

            ResolvedSchema resolved = resolveSchema(asyncApiRoot, rawNode);
            assertThat(resolved.getProperties().keySet()).as("Envelope %s property set", envelopeName)
                    .containsExactlyInAnyOrder(
                            "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
                "payload");
            assertThat(resolved.getRequired()).as("Envelope %s required fields", envelopeName)
                    .containsExactlyInAnyOrder(
                            "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
                "payload");

            // event_version minimum: 1 must be inherited from EventEnvelope base
            assertThat(resolved.getProperties().get("event_version").path("minimum").asInt())
                    .as("event_version minimum: 1 must be inherited in %s", envelopeName)
                    .isEqualTo(1);
        }
    }

    @Test
    @DisplayName("All $ref pointers in market-asyncapi.yaml resolve to existing targets")
    void allRefsResolveCleanly() {
        assertAllRefsResolve(asyncApiRoot);
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_PUBLISHED: resolved message payload matches GoalNotificationPayloadDto exactly")
    void publishedPayloadMatchesSchema() throws Exception {
        GoalNotificationPayloadDto payload = createBasePayloadBuilder()
                .confirmedAmount(0L)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalPublished",
                GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED,
                payload,
                false,
                false
        );
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_CLOSING_SOON: resolved message payload matches GoalNotificationPayloadDto exactly")
    void closingSoonPayloadMatchesSchema() throws Exception {
        GoalNotificationPayloadDto payload = createBasePayloadBuilder()
                .confirmedAmount(450L)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalClosingSoon",
                GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON,
                payload,
                false,
                false
        );
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_FUNDED: resolved message payload matches GoalNotificationPayloadDto exactly")
    void fundedPayloadMatchesSchema() throws Exception {
        GoalNotificationPayloadDto payload = createBasePayloadBuilder()
                .confirmedAmount(500L)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalFunded",
                GoalNotificationType.COLLECTIVE_GOAL_FUNDED,
                payload,
                false,
                false
        );
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_FAILED: resolved message payload matches GoalNotificationPayloadDto with coins_outcome")
    void failedPayloadMatchesSchema() throws Exception {
        GoalNotificationPayloadDto refundPayload = createBasePayloadBuilder()
                .confirmedAmount(300L)
                .coinsOutcome(GoalCoinsOutcome.REFUNDED)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalFailed",
                GoalNotificationType.COLLECTIVE_GOAL_FAILED,
                refundPayload,
                true,
                false
        );

        GoalNotificationPayloadDto forfeitPayload = createBasePayloadBuilder()
                .confirmedAmount(300L)
                .coinsOutcome(GoalCoinsOutcome.FORFEITED)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalFailed",
                GoalNotificationType.COLLECTIVE_GOAL_FAILED,
                forfeitPayload,
                true,
                false
        );
    }

    @Test
    @DisplayName("COLLECTIVE_GOAL_CANCELLED: resolved message payload matches GoalNotificationPayloadDto with coins_outcome and cancel_reason")
    void cancelledPayloadMatchesSchema() throws Exception {
        GoalNotificationPayloadDto profCancelledPayload = createBasePayloadBuilder()
                .confirmedAmount(200L)
                .coinsOutcome(GoalCoinsOutcome.REFUNDED)
                .cancelReason(GoalCancelReason.PROFESSOR)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalCancelled",
                GoalNotificationType.COLLECTIVE_GOAL_CANCELLED,
                profCancelledPayload,
                true,
                true
        );

        GoalNotificationPayloadDto archivedCancelledPayload = createBasePayloadBuilder()
                .confirmedAmount(200L)
                .coinsOutcome(GoalCoinsOutcome.REFUNDED)
                .cancelReason(GoalCancelReason.COURSE_ARCHIVED)
                .build();

        validateMessageAndPayload(
                asyncApiRoot,
                "CollectiveGoalCancelled",
                GoalNotificationType.COLLECTIVE_GOAL_CANCELLED,
                archivedCancelledPayload,
                true,
                true
        );
    }

    @Test
    @DisplayName("Integration with tpi-notifications is documented as pending (x-consumers)")
    void notificationsIntegrationDocumentedAsPending() {
        JsonNode consumers = asyncApiRoot.path("x-consumers");
        assertThat(consumers.isArray() && !consumers.isEmpty()).isTrue();

        JsonNode notifConsumer = consumers.get(0);
        assertThat(notifConsumer.path("name").asText()).isEqualTo("tpi-notifications");
        assertThat(notifConsumer.path("status").asText()).isEqualTo("PENDING_SUPPORT");
        assertThat(notifConsumer.path("description").asText()).contains("Task-9559");
    }

    @Test
    @DisplayName("Negative test: contract verification fails when payload property type diverges")
    void divergentContractFailsValidationNegativeTest() throws Exception {
        YAMLMapper yamlMapper = new YAMLMapper();
        File divergentFile = Paths.get("src", "test", "resources", "contracts", "divergent-market-asyncapi.yaml").toFile();
        assertThat(divergentFile).exists();
        JsonNode divergentRoot = yamlMapper.readTree(divergentFile);

        GoalNotificationPayloadDto payload = createBasePayloadBuilder()
                .confirmedAmount(0L)
                .build();

        assertThatThrownBy(() -> validateMessageAndPayload(
                divergentRoot,
                "CollectiveGoalPublished",
                GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED,
                payload,
                false,
                false
        )).isInstanceOf(AssertionError.class)
          .hasMessageContaining("target_amount");
    }

    private static GoalNotificationPayloadDto.GoalNotificationPayloadDtoBuilder createBasePayloadBuilder() {
        return GoalNotificationPayloadDto.builder()
                .goalId(GOAL_REF)
                .courseId("COURSE_PROG4_2026")
                .title("Meta Examen Parcial")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo Protector")
                .targetAmount(500L)
                .closesAt(CLOSES_AT)
                .professorId("prof-smith")
                .recipientUserIds(List.of("student-1", "student-2"));
    }

    private static void validateMessageAndPayload(
            JsonNode root,
            String messageKey,
            GoalNotificationType expectedType,
            GoalNotificationPayloadDto sampleDto,
            boolean expectCoinsOutcome,
            boolean expectCancelReason) throws Exception {

        // 1. Resolve message component
        JsonNode messageNode = root.path("components").path("messages").path(messageKey);
        assertThat(messageNode.isMissingNode()).as("Message %s must exist", messageKey).isFalse();

        // 2. Resolve envelope schema via message payload $ref
        JsonNode envelopeRefNode = messageNode.path("payload");
        assertThat(envelopeRefNode.has("$ref")).as("Message payload must contain $ref").isTrue();
        ResolvedSchema resolvedEnvelope = resolveSchema(root, envelopeRefNode);

        // 3. Verify envelope properties and constraints
        Set<String> expectedEnvelopeFields = Set.of(
                "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
                "payload");
        assertThat(resolvedEnvelope.getProperties().keySet()).as("Envelope properties of %s", messageKey)
                .isEqualTo(expectedEnvelopeFields);
        assertThat(resolvedEnvelope.getRequired()).as("Envelope required of %s", messageKey)
                .isEqualTo(expectedEnvelopeFields);

        assertThat(resolvedEnvelope.getProperties().get("event_version").path("minimum").asInt())
                .as("event_version minimum: 1 must be present in envelope of %s", messageKey)
                .isEqualTo(1);
        assertThat(resolvedEnvelope.getProperties().get("event_id").path("format").asText()).isEqualTo("uuid");
        assertThat(resolvedEnvelope.getProperties().get("timestamp").path("format").asText()).isEqualTo("date-time");

        JsonNode eventTypeProp = resolvedEnvelope.getProperties().get("event_type");
        if (eventTypeProp.has("enum")) {
            assertThat(getEnumValues(eventTypeProp))
                    .as("Envelope event_type enum for %s", messageKey)
                    .containsExactly(expectedType.name());
        }

        // 4. Resolve domain payload schema from envelope's payload property
        JsonNode payloadPropNode = resolvedEnvelope.getProperties().get("payload");
        assertThat(payloadPropNode).as("Envelope must define payload property").isNotNull();
        ResolvedSchema resolvedPayload = resolveSchema(root, payloadPropNode);

        // 5. Compare EXACT property set against serialized GoalNotificationPayloadDto
        String json = jsonMapper.writeValueAsString(sampleDto);
        JsonNode jsonNode = jsonMapper.readTree(json);
        Set<String> jsonKeys = getFieldNames(jsonNode);
        Set<String> schemaPropertyNames = resolvedPayload.getProperties().keySet();

        assertThat(schemaPropertyNames)
                .as("Schema properties for %s must match serialized JSON keys exactly", expectedType)
                .isEqualTo(jsonKeys);

        // 6. Compare EXACT required fields
        Set<String> expectedRequired = new LinkedHashSet<>(List.of(
                "goal_id", "course_id", "title", "benefit_type", "benefit_title",
                "target_amount", "confirmed_amount", "closes_at", "professor_id", "recipient_user_ids"));
        if (expectCoinsOutcome) {
            expectedRequired.add("coins_outcome");
        }
        if (expectCancelReason) {
            expectedRequired.add("cancel_reason");
        }
        assertThat(resolvedPayload.getRequired())
                .as("Schema required fields for %s must match expected exactly", expectedType)
                .isEqualTo(expectedRequired);

        // 7. Verify types, formats, and constraints for each domain property
        validatePropertyTypeAndFormat(resolvedPayload, "goal_id", "string", "uuid");
        validatePropertyTypeAndFormat(resolvedPayload, "course_id", "string", null);
        validatePropertyTypeAndFormat(resolvedPayload, "title", "string", null);
        validatePropertyTypeAndFormat(resolvedPayload, "benefit_type", "string", null);
        validatePropertyTypeAndFormat(resolvedPayload, "benefit_title", "string", null);
        validatePropertyTypeAndFormat(resolvedPayload, "target_amount", "integer", "int64");
        validatePropertyTypeAndFormat(resolvedPayload, "confirmed_amount", "integer", "int64");
        validatePropertyTypeAndFormat(resolvedPayload, "closes_at", "string", "date-time");
        validatePropertyTypeAndFormat(resolvedPayload, "professor_id", "string", null);

        // recipient_user_ids: array of string
        JsonNode recipientProp = resolvedPayload.getProperties().get("recipient_user_ids");
        assertThat(recipientProp.path("type").asText()).as("recipient_user_ids type").isEqualTo("array");
        assertThat(recipientProp.path("items").path("type").asText()).as("recipient_user_ids item type").isEqualTo("string");

        // 8. Verify enums against Java enum types
        Set<String> expectedBenefitTypes = Arrays.stream(GoalBenefitType.values())
                .map(Enum::name)
                .collect(Collectors.toSet());
        assertThat(getEnumValues(resolvedPayload.getProperties().get("benefit_type")))
                .as("benefit_type enum values")
                .isEqualTo(expectedBenefitTypes);

        if (expectCoinsOutcome) {
            validatePropertyTypeAndFormat(resolvedPayload, "coins_outcome", "string", null);
            Set<String> expectedCoinsOutcomes = Arrays.stream(GoalCoinsOutcome.values())
                    .map(Enum::name)
                    .collect(Collectors.toSet());
            assertThat(getEnumValues(resolvedPayload.getProperties().get("coins_outcome")))
                    .as("coins_outcome enum values")
                    .isEqualTo(expectedCoinsOutcomes);
        } else {
            assertThat(schemaPropertyNames).doesNotContain("coins_outcome");
        }

        if (expectCancelReason) {
            validatePropertyTypeAndFormat(resolvedPayload, "cancel_reason", "string", null);
            Set<String> expectedCancelReasons = Arrays.stream(GoalCancelReason.values())
                    .map(Enum::name)
                    .collect(Collectors.toSet());
            assertThat(getEnumValues(resolvedPayload.getProperties().get("cancel_reason")))
                    .as("cancel_reason enum values")
                    .isEqualTo(expectedCancelReasons);
        } else {
            assertThat(schemaPropertyNames).doesNotContain("cancel_reason");
        }
    }

    private static void validatePropertyTypeAndFormat(
            ResolvedSchema schema, String propertyName, String expectedType, String expectedFormat) {
        JsonNode propNode = schema.getProperties().get(propertyName);
        assertThat(propNode).as("Property '%s' must be present in schema", propertyName).isNotNull();
        assertThat(propNode.path("type").asText())
                .as("Property '%s' expected type '%s'", propertyName, expectedType)
                .isEqualTo(expectedType);
        if (expectedFormat != null) {
            assertThat(propNode.path("format").asText())
                    .as("Property '%s' expected format '%s'", propertyName, expectedFormat)
                    .isEqualTo(expectedFormat);
        }
    }

    private static void assertAllRefsResolve(JsonNode root) {
        Deque<JsonNode> stack = new ArrayDeque<>();
        stack.push(root);
        int refCount = 0;
        while (!stack.isEmpty()) {
            JsonNode node = stack.pop();
            if (node.isObject()) {
                if (node.has("$ref")) {
                    String ref = node.get("$ref").asText();
                    JsonNode resolved = resolveRef(root, ref);
                    assertThat(resolved.isMissingNode())
                            .as("Reference '%s' must resolve to an existing node", ref)
                            .isFalse();
                    refCount++;
                }
                node.fields().forEachRemaining(entry -> stack.push(entry.getValue()));
            } else if (node.isArray()) {
                node.forEach(stack::push);
            }
        }
        assertThat(refCount).as("AsyncAPI document must declare and resolve $ref pointers").isGreaterThan(10);
    }

    static JsonNode resolveRef(JsonNode root, String ref) {
        if (ref == null || !ref.startsWith("#/")) {
            throw new AssertionError("Invalid or unsupported $ref: " + ref);
        }
        String[] tokens = ref.substring(2).split("/");
        JsonNode current = root;
        for (String token : tokens) {
            current = current.path(token);
            if (current.isMissingNode()) {
                throw new AssertionError("Could not resolve $ref '" + ref + "' at token: " + token);
            }
        }
        if (current.has("$ref")) {
            return resolveRef(root, current.get("$ref").asText());
        }
        return current;
    }

    static ResolvedSchema resolveSchema(JsonNode root, JsonNode schemaNode) {
        if (schemaNode.has("$ref")) {
            return resolveSchema(root, resolveRef(root, schemaNode.get("$ref").asText()));
        }

        ResolvedSchema resolved = new ResolvedSchema(schemaNode);

        if (schemaNode.has("allOf") && schemaNode.get("allOf").isArray()) {
            for (JsonNode subNode : schemaNode.get("allOf")) {
                ResolvedSchema subResolved = resolveSchema(root, subNode);
                resolved.properties.putAll(subResolved.properties);
                resolved.required.addAll(subResolved.required);
            }
        }

        if (schemaNode.has("properties") && schemaNode.get("properties").isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = schemaNode.get("properties").fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                resolved.properties.put(entry.getKey(), entry.getValue());
            }
        }

        if (schemaNode.has("required") && schemaNode.get("required").isArray()) {
            for (JsonNode req : schemaNode.get("required")) {
                resolved.required.add(req.asText());
            }
        }

        return resolved;
    }

    static class ResolvedSchema {
        private final Map<String, JsonNode> properties = new LinkedHashMap<>();
        private final Set<String> required = new LinkedHashSet<>();
        private final JsonNode rawNode;

        ResolvedSchema(JsonNode rawNode) {
            this.rawNode = rawNode;
        }

        Map<String, JsonNode> getProperties() {
            return properties;
        }

        Set<String> getRequired() {
            return required;
        }

        JsonNode getRawNode() {
            return rawNode;
        }
    }

    @Test
    @DisplayName("PARAMETER_CATALOG_DECLARED is documented on market.events keyed T09_MARKET and matches the catalog")
    void parameterCatalogDeclaredMatchesTheCatalogSnapshot() {
        JsonNode message = asyncApiRoot.path("components").path("messages").path("ParameterCatalogDeclared");
        assertThat(message.path("name").asText()).isEqualTo(ParameterCatalog.EVENT_TYPE);
        assertThat(message.path("bindings").path("kafka").path("key").path("enum").get(0).asText())
                .isEqualTo(ParameterCatalog.OWNER_MICROSERVICE);
        assertThat(asyncApiRoot.path("channels").path("marketEvents").path("messages")
                .path("parameterCatalogDeclared").path("$ref").asText())
                .isEqualTo("#/components/messages/ParameterCatalogDeclared");

        JsonNode example = message.path("examples").get(0).path("payload");
        JsonNode payload = jsonMapper.valueToTree(new ParameterCatalog().snapshot());
        assertThat(example.path("event_type").asText()).isEqualTo(ParameterCatalog.EVENT_TYPE);
        assertThat(example.path("event_version").asInt()).isEqualTo(1);
        assertThat(example.path("payload")).isEqualTo(payload);
        assertThat(getFieldNames(asyncApiRoot.path("components").path("schemas")
                .path("ParameterCatalogDeclaredPayload").path("properties")))
                .isEqualTo(getFieldNames(payload));
    }

    @Test
    @DisplayName("administration.events is no longer documented as consumed: the parameter cache had no reader")
    void administrationEventsAreNotConsumed() {
        assertThat(asyncApiRoot.path("channels").has("administrationEvents")).isFalse();
        assertThat(asyncApiRoot.path("operations").has("receiveAdministrationEvents")).isFalse();
        JsonNode messages = asyncApiRoot.path("components").path("messages");
        assertThat(messages.has("ParameterDefinitionCreated")).isFalse();
        assertThat(messages.has("GlobalConfigurationChanged")).isFalse();
        assertThat(asyncApiRoot.path("operations").fieldNames()).toIterable()
                .noneMatch(name -> asyncApiRoot.path("operations").path(name).path("action").asText()
                        .equals("receive") && asyncApiRoot.path("operations").path(name).path("channel")
                        .path("$ref").asText().contains("administration"));
    }

    private static Set<String> getFieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        Iterator<String> iterator = node.fieldNames();
        while (iterator.hasNext()) {
            names.add(iterator.next());
        }
        return names;
    }

    private static Set<String> getEnumValues(JsonNode propNode) {
        JsonNode enumNode = propNode.path("enum");
        if (!enumNode.isArray()) {
            return Collections.emptySet();
        }
        Set<String> values = new HashSet<>();
        for (JsonNode val : enumNode) {
            values.add(val.asText());
        }
        return values;
    }
}

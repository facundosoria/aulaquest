package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.parameters.ParameterCatalog;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the JSON of {@code PARAMETER_CATALOG_DECLARED}: the body the outbox stores and the dispatcher sends
 * as the Backoffice reads it (snake_case, {@code event_version} 1, null {@code organization_id}).
 */
class ParameterCatalogDeclaredWireTest {

    private static final Pattern SNAKE_CASE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");

    private final ParameterCatalog catalog = new ParameterCatalog();

    private JsonNode wire() {
        EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.randomUUID(), "PARAMETER_CATALOG_DECLARED", 1,
                Instant.parse("2026-10-23T12:00:00Z"), "tema-05-practical-challenge-service",
                new ParameterCatalogDeclaredPayload(ParameterCatalog.OWNER_MICROSERVICE,
                        ParameterCatalog.CATALOG_VERSION, catalog.toDeclaredParameters()));
        return PlatformEventOutboxService.wireMapper()
                .readTree(PlatformEventOutboxService.wireMapper().writeValueAsString(envelope));
    }

    @Test
    void envelopeCarriesTheBaseFieldsAndAnExplicitGlobalOrganization() {
        JsonNode json = wire();

        assertThat(keys(json)).containsExactlyInAnyOrder(
                "event_id", "event_type", "event_version", "timestamp", "producer", "payload", "organization_id");
        assertThat(json.get("organization_id").isNull()).isTrue();
        assertThat(json.get("event_type").stringValue()).isEqualTo("PARAMETER_CATALOG_DECLARED");
        assertThat(json.get("event_version").intValue()).isEqualTo(1);
        assertThat(json.get("producer").stringValue()).isEqualTo("tema-05-practical-challenge-service");
        assertThat(json.get("timestamp").stringValue()).isEqualTo("2026-10-23T12:00:00Z");
    }

    @Test
    void payloadDeclaresTheOwnerTheVersionAndTheParameters() {
        JsonNode payload = wire().get("payload");

        assertThat(keys(payload)).containsExactlyInAnyOrder("owner_microservice", "catalog_version", "parameters");
        assertThat(payload.get("owner_microservice").stringValue()).isEqualTo("T05_PRACTICES");
        assertThat(payload.get("catalog_version").intValue()).isEqualTo(ParameterCatalog.CATALOG_VERSION);
        assertThat(payload.get("parameters").size()).isEqualTo(catalog.toDeclaredParameters().size());
    }

    @Test
    void everyParameterUsesTheContractFieldNames() {
        for (JsonNode parameter : wire().get("payload").get("parameters")) {
            assertThat(keys(parameter)).containsExactlyInAnyOrder("param_key", "name", "description",
                    "parameter_type", "scope", "value_type", "default_value", "validation_rules", "readiness");
            assertThat(parameter.get("param_key").stringValue()).startsWith("t05.");
            assertThat(parameter.get("scope").stringValue()).isEqualTo("ORGANIZATION");
        }
    }

    @Test
    void noFieldNameOfTheEventIsCamelCase() {
        Set<String> offenders = new HashSet<>();
        collectNonSnakeCase(wire(), offenders);

        assertThat(offenders).isEmpty();
    }

    @Test
    void theKafkaKeyIsTheOwnerNotABusinessId() {
        PlatformEventOutboxService outbox = org.mockito.Mockito.mock(PlatformEventOutboxService.class);
        PlatformEventBusProperties properties = new PlatformEventBusProperties();
        ParameterCatalogDeclaredPayload payload = new ParameterCatalogDeclaredPayload("T05_PRACTICES", 1,
                catalog.toDeclaredParameters());

        new EventPublisher(properties, outbox, null, null).publishParameterCatalogDeclared(payload);

        org.mockito.Mockito.verify(outbox).enqueue("PARAMETER_CATALOG_DECLARED", "T05_PRACTICES",
                PlatformEventAggregateType.CATALOG, null, payload);
    }

    private static Set<String> keys(JsonNode node) {
        return new HashSet<>(node.propertyNames());
    }

    private static void collectNonSnakeCase(JsonNode node, Set<String> offenders) {
        for (String name : node.propertyNames()) {
            if (!SNAKE_CASE.matcher(name).matches()) {
                offenders.add(name);
            }
            collectNonSnakeCase(node.get(name), offenders);
        }
    }
}

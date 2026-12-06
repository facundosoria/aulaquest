package ar.edu.utn.frc.tup.p4.shared.events;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Validates the serialized CHALLENGE_ARCHIVED event against docs/contracts/challenge-archived-schema.json. */
class ChallengeArchivedSchemaValidationTest {
    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID USER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant ARCHIVED_AT = Instant.parse("2026-10-17T15:00:00Z");

    private static ObjectMapper objectMapper;
    private static JsonSchema schema;

    @BeforeAll
    static void loadSchema() throws Exception {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(Path.of("docs/contracts/challenge-archived-schema.json").toUri());
    }

    @Test
    void archivedEventWithUserMatchesSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(archivedEvent(USER_ID)));

        assertThat(schema.validate(event)).as("schema violations").isEmpty();
    }

    @Test
    void archivedEventWithoutUserMatchesSchema() throws Exception {
        JsonNode event = objectMapper.readTree(objectMapper.writeValueAsString(archivedEvent(null)));

        assertThat(event.get("payload").has("performed_by_user_id")).isFalse();
        assertThat(schema.validate(event)).as("schema violations").isEmpty();
    }

    @Test
    void missingRequiredFieldFailsValidation() throws Exception {
        ObjectNode event = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(archivedEvent(USER_ID)));
        ((ObjectNode) event.get("payload")).remove("challenge_id");

        Set<ValidationMessage> violations = schema.validate(event);

        assertThat(violations).as("expected a required-field violation").isNotEmpty();
        assertThat(violations)
                .as("expected the violation to name the missing field")
                .anyMatch(violation -> violation.getMessage().contains("challenge_id"));
    }

    @Test
    void unknownEventTypeFailsValidation() throws Exception {
        ObjectNode event = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(archivedEvent(USER_ID)));
        event.put("event_type", "CHALLENGE_PUBLISHED");

        Set<ValidationMessage> violations = schema.validate(event);

        assertThat(violations).as("expected an event_type violation").isNotEmpty();
        assertThat(violations)
                .as("expected the violation to name event_type")
                .anyMatch(violation -> violation.getMessage().contains("event_type"));
    }

    private Event<ChallengeArchivedPayload> archivedEvent(UUID performedByUserId) {
        ChallengeArchivedPayload payload = new ChallengeArchivedPayload(CHALLENGE_ID, ARCHIVED_AT, performedByUserId);
        return new Event<>(EVENT_ID, ChallengeEventTypes.CHALLENGE_ARCHIVED, ARCHIVED_AT, TestOrganizations.TEST_ORGANIZATION, payload);
    }
}

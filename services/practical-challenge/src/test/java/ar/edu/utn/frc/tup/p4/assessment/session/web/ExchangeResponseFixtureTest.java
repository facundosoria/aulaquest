package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKey;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKeyParser;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockChallengeEnvironmentAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ExchangeResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ExchangeResponseFixtureTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Additive activation members of the current wire, absent from the legacy canonical fixture. */
    private static final List<String> ACTIVATION_MEMBERS = List.of("activation_supported",
            "activation_required", "activation_state", "activated_at", "attempt_mode", "assistant_requires_student_key");

    private JsonNode fixture() throws Exception {
        try (InputStream input = getClass().getResourceAsStream(
                "/assessment/session/exchange-response-java-node.json")) {
            assertThat(input).as("Shared Java + Node exchange response").isNotNull();
            return MAPPER.readTree(input);
        }
    }

    private JsonNode currentFixture() throws Exception {
        ObjectNode current = ((ObjectNode) fixture()).deepCopy();
        current.put("activation_supported", true);
        current.put("activation_required", false);
        current.put("activation_state", "NOT_REQUIRED");
        current.putNull("activated_at");
        current.put("attempt_mode", "PRACTICE");
        current.put("assistant_requires_student_key", false);
        return current;
    }

    @Test
    void theLegacySharedFixtureKeepsTheOldWireContract() throws Exception {
        JsonNode legacy = fixture();

        assertThat(ACTIVATION_MEMBERS).allMatch(member -> !legacy.has(member));
        assertThat(legacy.get("session_id").asString()).isEqualTo("11111111-1111-4111-8111-111111111111");
        assertThat(legacy.get("attempt_id").asString()).isEqualTo("22222222-2222-4222-8222-222222222222");
        assertThat(legacy.get("session_token").asString()).isEqualTo("mock.assessment.hu23-c-fixture");
        assertThat(legacy.get("expires_at").asString()).isEqualTo("2026-10-03T12:30:00Z");
        assertThat(legacy.get("attempt_deadline").asString()).isEqualTo("2026-10-03T14:00:00Z");
        assertThat(legacy.get("heartbeat_interval_sec").asInt()).isEqualTo(20);
        assertThat(legacy.get("repo").get("branch").asString()).isEqualTo("main");
    }

    @Test
    void theCurrentWireAddsTheActivationSnapshotWithoutChangingTheLegacyFixture() throws Exception {
        JsonNode legacy = fixture();
        JsonNode current = currentFixture();

        ExchangeResponse response = MAPPER.treeToValue(current, ExchangeResponse.class);

        JsonNode serialized = MAPPER.readTree(MAPPER.writeValueAsString(response));
        assertThat(serialized).isEqualTo(current);
        assertThat(serialized.get("activation_supported").asBoolean()).isTrue();
        assertThat(serialized.get("activation_required").asBoolean()).isFalse();
        assertThat(serialized.get("activation_state").asString()).isEqualTo("NOT_REQUIRED");
        assertThat(serialized.get("activated_at").isNull()).isTrue();
        assertThat(((ObjectNode) current).deepCopy().remove(ACTIVATION_MEMBERS)).isEqualTo(legacy);
        assertThat(response.sessionId()).isEqualTo(UUID.fromString("11111111-1111-4111-8111-111111111111"));
        assertThat(response.attemptId()).isEqualTo("22222222-2222-4222-8222-222222222222");
        assertThat(response.sessionToken()).isEqualTo("mock.assessment.hu23-c-fixture");
        assertThat(response.expiresAt()).isBefore(response.attemptDeadline());
        assertThat(response.heartbeatIntervalSec()).isEqualTo(20);
        assertThat(response.repo().url()).endsWith("/assessment/git/" + response.sessionId() + "/repo.git");
        assertThat(response.repo().branch()).isEqualTo("main");
        assertThat(response.repo().authorLogin()).isEqualTo("fixture-student");
        assertThat(response.repo().authorEmail()).isEqualTo("fixture-student@example.test");
        assertThat(response.limits()).isEqualTo(new ExchangeResponse.Limits(1_048_576, 500, 262_144, 600));
        DeviceKey key = new DeviceKeyParser().parse(response.devicePublicKey());
        assertThat(key.spkiBase64()).isEqualTo(response.devicePublicKey());
        assertThat(key.keyId()).isEqualTo(response.keyId());
    }

    @Test
    void theM4StackAndPolicyExactlyMatchTheSharedFixture() throws Exception {
        JsonNode json = fixture();
        MockChallengeEnvironmentAdapter environment = new MockChallengeEnvironmentAdapter();
        AttemptEntity attempt = AttemptEntity.builder().id("fixture-attempt").studentId("fixture-student").build();

        JsonNode stack = MAPPER.valueToTree(environment.stackOf(attempt));
        assertThat(stack).isEqualTo(json.get("stack"));
        assertThat(environment.aiPolicyOf(attempt)).isEqualTo(json.get("ai_policy").asString());
        AttemptEntity deniedAttempt = AttemptEntity.builder().id("fixture-attempt").studentId("fixture-student")
                .llmAllowed(false).build();
        assertThat(environment.aiPolicyOf(deniedAttempt)).isEqualTo("NONE");
    }
}

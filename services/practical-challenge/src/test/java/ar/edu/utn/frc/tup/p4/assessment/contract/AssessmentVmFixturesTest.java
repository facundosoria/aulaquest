package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** BK-4 golden compatibility checks for the desktop microVM event fixtures. */
class AssessmentVmFixturesTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String ENVIRONMENT = "/fixtures/vm/env-reported-vm-v1.json";
    private static final String PTY = "/fixtures/vm/pty-execution-v1.json";
    private static final String EDITOR = "/fixtures/vm/editor-events-v1.json";

    @Test
    void acceptsTheOfficialVmEnvironmentFixtureWithoutDocker() throws IOException {
        JsonNode fixture = read(ENVIRONMENT);
        JsonNode input = fixture.path("input");

        assertEvent(input, fixture.path("expected"));
        assertThat(input.path("payload").path("dockerVersion").asString()).containsIgnoringCase("qemu")
                .doesNotContainIgnoringCase("docker");
        assertThat(input.path("payload").path("ideImageDigest").asString())
                .matches("sha256:[0-9a-f]{64}");
        assertThat(input.path("payload").path("toolchainImageDigests")).hasSize(1);
    }

    @Test
    void acceptsExecutorPtyCommandAndOutputFixtures() throws IOException {
        JsonNode fixture = read(PTY);
        JsonNode command = fixture.path("command");
        JsonNode output = fixture.path("output");

        assertEvent(command.path("input"), command.path("expected"));
        assertEvent(output.path("input"), output.path("expected"));
        assertThat(output.path("input").path("payload").path("commandEventId").asString())
                .isEqualTo(command.path("input").path("eventId").asString());
    }

    @Test
    void acceptsMonacoCopyAndPasteFixtures() throws IOException {
        JsonNode fixture = read(EDITOR);
        JsonNode copy = fixture.path("copy");
        JsonNode paste = fixture.path("paste");

        assertEvent(copy.path("input"), copy.path("expected"));
        assertEvent(paste.path("input"), paste.path("expected"));
        assertThat(paste.path("input").path("payload").path("content").asString()).isNotBlank();
        assertThat(paste.path("input").path("payload").path("origin").asString()).isEqualTo("UNKNOWN");
    }

    private void assertEvent(JsonNode input, JsonNode expected) {
        JsonNode payload = input.path("payload");
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString(input.path("eventId").asString()),
                UUID.fromString(input.path("sessionId").asString()),
                AssessmentStream.valueOf(input.path("stream").asString("CLIENT")),
                input.path("seq").longValue(),
                input.path("clientTs").asString(),
                input.path("type").asString(),
                input.path("typeVersion").intValue(),
                payload,
                expected.path("payloadHash").asString(),
                expected.path("prevHash").asString(),
                expected.path("eventHash").asString(),
                AssessmentEventSource.valueOf(input.path("source").asString()));

        AssessmentClientEventCatalog.validate(event);
        assertThat(AssessmentEventHasher.payloadHash(payload)).isEqualTo(expected.path("payloadHash").asString());
        assertThat(AssessmentEventHasher.eventHash(event)).isEqualTo(expected.path("eventHash").asString());
        assertThat(new String(JcsCanonicalizer.canonicalize(payload), StandardCharsets.UTF_8))
                .isEqualTo(expected.path("canonicalPayload").asString());
    }

    private JsonNode read(String resource) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            assertThat(stream).as("fixture %s", resource).isNotNull();
            return MAPPER.readTree(stream);
        }
    }
}

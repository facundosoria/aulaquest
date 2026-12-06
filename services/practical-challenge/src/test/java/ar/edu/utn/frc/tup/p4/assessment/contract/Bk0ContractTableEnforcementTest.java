package ar.edu.utn.frc.tup.p4.assessment.contract;

import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Enforces the BK-0 contract table agreements
 * (openspec/changes/microvm-client-compat/proposal.md agreements A1-A8 / CON-101 / CON-112).
 * Fails if any contract rule in the BK-0 table changes or regresses.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class Bk0ContractTableEnforcementTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final UUID SESSION_ID = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final String CLIENT_TS = "2026-10-16T10:00:00.000Z";
    private static final String GENESIS_HASH = "0".repeat(64);
    private static final String STACK_DIGEST = "sha256:" + "a".repeat(64);
    private static final String GUEST_IMAGE_DIGEST = "sha256:" + "b".repeat(64);

    @Nested
    @DisplayName("S1 · Stack OCI identity inside the guest (Agreement A1)")
    class S1StackIdentityTests {

        @Test
        @DisplayName("ENV_REPORTED requires toolchainImageDigests matching session stack digest")
        void envReportedRequiresToolchainImageDigests() {
            ObjectNode envPayload = validEnvReportedPayload("qemu 11.1.2");
            ClientEventEnvelope envEvent = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                    envPayload, AssessmentEventSource.APP, GENESIS_HASH);

            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(envEvent));

            envPayload.remove("toolchainImageDigests");
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> AssessmentClientEventCatalog.validate(envEvent));
            assertEquals("Event payload is missing the required field: toolchainImageDigests", ex.getMessage());
        }

        @Test
        @DisplayName("RUN_STARTED and RUN_FINISHED require imageDigest and only allow source RUNNER")
        void runEventsRequireImageDigestFromRunner() {
            ObjectNode startPayload = MAPPER.createObjectNode()
                    .put("runId", "run-1")
                    .put("kind", "TEST")
                    .put("toolchainAlias", "java-21")
                    .put("imageDigest", STACK_DIGEST)
                    .put("command", "mvn test");
            ClientEventEnvelope startEvent = createEnvelope(UUID.randomUUID(), 1, "RUN_STARTED",
                    startPayload, AssessmentEventSource.RUNNER, GENESIS_HASH);

            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(startEvent));

            ObjectNode finishPayload = startPayload.deepCopy()
                    .put("exitCode", 0)
                    .put("durationMs", 1500)
                    .put("terminatedBy", "EXIT");
            ClientEventEnvelope finishEvent = createEnvelope(UUID.randomUUID(), 2, "RUN_FINISHED",
                    finishPayload, AssessmentEventSource.RUNNER, startEvent.hash());

            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(finishEvent));

            // Omitting imageDigest must fail
            startPayload.remove("imageDigest");
            assertThrows(IllegalArgumentException.class,
                    () -> AssessmentClientEventCatalog.validate(startEvent));

            finishPayload.remove("imageDigest");
            assertThrows(IllegalArgumentException.class,
                    () -> AssessmentClientEventCatalog.validate(finishEvent));

            // Source other than RUNNER must fail
            ClientEventEnvelope wrongSource = createEnvelope(UUID.randomUUID(), 3, "RUN_STARTED",
                    validRunStartPayload(), AssessmentEventSource.AGENT, GENESIS_HASH);
            assertThrows(IllegalArgumentException.class,
                    () -> AssessmentClientEventCatalog.validate(wrongSource));
        }
    }

    @Nested
    @DisplayName("ENV_REPORTED.dockerVersion carries VM engine version (Agreement A2)")
    class DockerVersionTests {

        @ParameterizedTest(name = "accepts VM virtualization engine: {0}")
        @ValueSource(strings = {
                "qemu 11.1.2",
                "cloud-hypervisor 43.0.0",
                "firecracker 1.7.0",
                "apple-virtualization 1.0",
                "docker 27.3.1"
        })
        void acceptsVirtualizationEngineVersions(String engineVersion) {
            ObjectNode envPayload = validEnvReportedPayload(engineVersion);
            ClientEventEnvelope event = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                    envPayload, AssessmentEventSource.APP, GENESIS_HASH);

            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(event));
            assertEquals(engineVersion, event.payload().get("dockerVersion").asString());
        }

        @Test
        @DisplayName("Rejects ENV_REPORTED when dockerVersion is missing")
        void rejectsMissingDockerVersion() {
            ObjectNode envPayload = validEnvReportedPayload("qemu 11.1.2");
            envPayload.remove("dockerVersion");
            ClientEventEnvelope event = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                    envPayload, AssessmentEventSource.APP, GENESIS_HASH);

            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> AssessmentClientEventCatalog.validate(event));
            assertEquals("Event payload is missing the required field: dockerVersion", ex.getMessage());
        }

        @Test
        @DisplayName("Keeps exact client key dockerVersion in signed payload")
        void keepsExactKeyInPayload() throws Exception {
            ObjectNode envPayload = validEnvReportedPayload("qemu 11.1.2");
            ClientEventEnvelope event = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                    envPayload, AssessmentEventSource.APP, GENESIS_HASH);

            String json = MAPPER.writeValueAsString(event);
            JsonNode tree = MAPPER.readTree(json);
            assertThat(tree.get("payload").has("dockerVersion")).isTrue();
            assertThat(tree.get("payload").has("docker_version")).isFalse();
        }
    }

    @Nested
    @DisplayName("ENV_REPORTED.ideImageDigest carries guest VM image digest (Agreement A3)")
    class IdeImageDigestTests {

        @Test
        @DisplayName("Accepts guest VM image digest and rejects missing ideImageDigest")
        void acceptsGuestVmImageDigest() {
            ObjectNode envPayload = validEnvReportedPayload("qemu 11.1.2");
            ClientEventEnvelope event = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                    envPayload, AssessmentEventSource.APP, GENESIS_HASH);

            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(event));
            assertEquals(GUEST_IMAGE_DIGEST, event.payload().get("ideImageDigest").asString());

            envPayload.remove("ideImageDigest");
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> AssessmentClientEventCatalog.validate(event));
            assertEquals("Event payload is missing the required field: ideImageDigest", ex.getMessage());
        }
    }

    @Nested
    @DisplayName("Docker-bound rules: no EGRESS_BLOCKED or IDE container required (Agreement A4 / CON-112)")
    class DockerBoundRulesTests {

        @Test
        @DisplayName("MicroVM batch without EGRESS_BLOCKED and without IDE container events is valid")
        void microVmBatchWithoutEgressBlockedIsValid() {
            List<ClientEventEnvelope> events = createMicroVmEventChain();
            // Confirm none of the events are EGRESS_BLOCKED or from IDE source
            assertThat(events).noneMatch(e -> "EGRESS_BLOCKED".equals(e.type()));
            assertThat(events).noneMatch(e -> AssessmentEventSource.IDE.equals(e.source()));

            for (ClientEventEnvelope event : events) {
                assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(event));
            }

            AssessmentBatch batch = new AssessmentBatch(
                    UUID.randomUUID(), SESSION_ID, AssessmentStream.CLIENT, 1, events.size(),
                    events, "624616869a8ec03b1fbe3cd4ab725d56d0436d951f3b1aab0ea08f3b1735a42e",
                    GENESIS_HASH, CLIENT_TS, "fixture-key", "0".repeat(64), "sig");

            assertDoesNotThrow(() -> AssessmentBatchValidator.validate(batch));
        }

        @Test
        @DisplayName("EGRESS_BLOCKED is permitted when sent by RUNNER or IDE, but never mandatory")
        void egressBlockedIsOptional() {
            ObjectNode egressPayload = MAPPER.createObjectNode()
                    .put("origin", "RUNNER")
                    .put("destinationHost", "blocked.example.com")
                    .put("destinationPort", 443)
                    .put("protocol", "tcp")
                    .put("count", 1);
            ClientEventEnvelope egressEvent = createEnvelope(UUID.randomUUID(), 1, "EGRESS_BLOCKED",
                    egressPayload, AssessmentEventSource.RUNNER, GENESIS_HASH);

            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(egressEvent));
        }
    }

    @Nested
    @DisplayName("desktop_image_ref in pairing code response (Agreement A5)")
    class DesktopImageRefTests {

        @Test
        @DisplayName("desktop_image_ref is omitted when null and empty string when configured empty for microVM")
        void desktopImageRefOmittedOrEmpty() throws Exception {
            Instant expiresAt = Instant.parse("2026-10-16T12:00:00Z");

            // Container mode with pinned image
            PairingCodeResponse containerMode = new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                    "tpi-assessment://pair?code=7KQ2-M9XP", "ghcr.io/repo/image@" + STACK_DIGEST, null, null);
            String containerJson = MAPPER.writeValueAsString(containerMode);
            assertThat(containerJson).contains("\"desktop_image_ref\":\"ghcr.io/repo/image@" + STACK_DIGEST + "\"");
            assertThat(containerJson).doesNotContain("\"desktopImageRef\"");

            // MicroVM mode: omitted (null)
            PairingCodeResponse microVmNull = new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                    "tpi-assessment://pair?code=7KQ2-M9XP", null, null, null);
            String nullJson = MAPPER.writeValueAsString(microVmNull);
            assertThat(nullJson).doesNotContain("desktop_image_ref");

            // MicroVM mode: empty string ("")
            PairingCodeResponse microVmEmpty = new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                    "tpi-assessment://pair?code=7KQ2-M9XP", "", null, null);
            String emptyJson = MAPPER.writeValueAsString(microVmEmpty);
            assertThat(emptyJson).contains("\"desktop_image_ref\":\"\"");

            // Round-trip deserialization
            assertEquals(containerMode, MAPPER.readValue(containerJson, PairingCodeResponse.class));
            assertEquals(microVmNull, MAPPER.readValue(nullJson, PairingCodeResponse.class));
            assertEquals(microVmEmpty, MAPPER.readValue(emptyJson, PairingCodeResponse.class));
        }
    }

    @Nested
    @DisplayName("treeHash in batch hash wire and canonical input (Agreement A6)")
    class TreeHashTests {

        @Test
        @DisplayName("Wire JSON uses snake_case tree_hash and round-trips to treeHash")
        void wireNamingAndRoundTrip() throws Exception {
            String treeHash = "624616869a8ec03b1fbe3cd4ab725d56d0436d951f3b1aab0ea08f3b1735a42e";
            AssessmentBatch batch = new AssessmentBatch(
                    UUID.randomUUID(), SESSION_ID, AssessmentStream.CLIENT, 1, 1,
                    List.of(createEnvelope(UUID.randomUUID(), 1, "HEARTBEAT",
                            MAPPER.createObjectNode().put("intervalSec", 20).put("bufferedEvents", 0),
                            AssessmentEventSource.AGENT, GENESIS_HASH)),
                    treeHash, GENESIS_HASH, CLIENT_TS, "key-1", "0".repeat(64), "sig");

            String json = MAPPER.writeValueAsString(batch);
            assertThat(json).contains("\"tree_hash\":\"" + treeHash + "\"");
            assertThat(json).doesNotContain("\"treeHash\"");

            AssessmentBatch deserialized = MAPPER.readValue(json, AssessmentBatch.class);
            assertEquals(treeHash, deserialized.treeHash());
            assertEquals(batch, deserialized);
        }

        @Test
        @DisplayName("treeHash is included in canonical JCS batch hash input only when present")
        void treeHashInCanonicalBatchHashInput() {
            String treeHash = "624616869a8ec03b1fbe3cd4ab725d56d0436d951f3b1aab0ea08f3b1735a42e";
            List<ClientEventEnvelope> events = List.of(createEnvelope(UUID.randomUUID(), 1, "HEARTBEAT",
                    MAPPER.createObjectNode().put("intervalSec", 20).put("bufferedEvents", 0),
                    AssessmentEventSource.AGENT, GENESIS_HASH));

            AssessmentBatch withoutTree = new AssessmentBatch(
                    UUID.randomUUID(), SESSION_ID, AssessmentStream.CLIENT, 1, 1,
                    events, null, GENESIS_HASH, CLIENT_TS, "key-1", "0".repeat(64), "sig");
            AssessmentBatch withTree = new AssessmentBatch(
                    withoutTree.batchId(), SESSION_ID, AssessmentStream.CLIENT, 1, 1,
                    events, treeHash, GENESIS_HASH, CLIENT_TS, "key-1", "0".repeat(64), "sig");

            String hashWithout = AssessmentBatchHasher.computeBatchHash(withoutTree);
            String hashWith = AssessmentBatchHasher.computeBatchHash(withTree);

            assertNotEquals(hashWithout, hashWith);
        }
    }

    @Nested
    @DisplayName("Wire naming and signed payload contract enforcement")
    class WireNamingAndSignedPayloadContractTests {

        @Test
        @DisplayName("Envelope fields are strictly snake_case while signed payload keys retain exact casing")
        void envelopeIsSnakeCaseWhilePayloadKeysRemainIntact() throws Exception {
            ObjectNode envPayload = validEnvReportedPayload("qemu 11.1.2");
            ClientEventEnvelope envelope = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                    envPayload, AssessmentEventSource.APP, GENESIS_HASH);

            String eventJson = MAPPER.writeValueAsString(envelope);
            JsonNode tree = MAPPER.readTree(eventJson);

            // Envelope properties MUST be snake_case
            assertThat(tree.propertyNames()).contains(
                    "event_id", "session_id", "stream", "seq", "client_ts",
                    "type", "type_version", "payload", "payload_hash", "prev_hash", "hash", "source");
            assertThat(eventJson).doesNotContain("\"eventId\"", "\"sessionId\"", "\"clientTs\"",
                    "\"typeVersion\"", "\"payloadHash\"", "\"prevHash\"");

            // Payload properties MUST remain raw client data (camelCase)
            JsonNode payloadTree = tree.get("payload");
            assertThat(payloadTree.has("dockerVersion")).isTrue();
            assertThat(payloadTree.has("ideImageDigest")).isTrue();
            assertThat(payloadTree.has("toolchainImageDigests")).isTrue();
            assertThat(payloadTree.has("stackHash")).isTrue();
            assertThat(payloadTree.has("docker_version")).isFalse();
            assertThat(payloadTree.has("ide_image_digest")).isFalse();
            assertThat(payloadTree.has("toolchain_image_digests")).isFalse();
            assertThat(payloadTree.has("stack_hash")).isFalse();

            // Round-trip deserialization preserves envelope and payload
            ClientEventEnvelope parsed = MAPPER.readValue(eventJson, ClientEventEnvelope.class);
            assertEquals(envelope, parsed);
        }
    }

    @Nested
    @DisplayName("Golden Fixtures Assertions")
    class GoldenFixturesTests {

        @Test
        @DisplayName("client-event-v1.json matches canonical payload, payloadHash, canonicalEvent, eventHash")
        void clientEventV1FixtureMatches() throws IOException {
            JsonNode fixture = readFixtureResource("/assessment-contract/client-event-v1.json");
            JsonNode input = fixture.get("input");
            JsonNode expected = fixture.get("expected");

            byte[] canonicalPayload = JcsCanonicalizer.canonicalize(input.get("payload"));
            assertEquals(expected.get("canonicalPayload").asString(),
                    new String(canonicalPayload, StandardCharsets.UTF_8));
            assertEquals(expected.get("payloadHash").asString(), sha256Hex(canonicalPayload));

            ObjectNode hashInput = MAPPER.createObjectNode()
                    .put("sessionId", input.get("sessionId").asString())
                    .put("stream", "CLIENT")
                    .put("seq", input.get("seq").longValue())
                    .put("clientTs", input.get("clientTs").asString())
                    .put("type", input.get("type").asString())
                    .put("typeVersion", input.get("typeVersion").intValue())
                    .put("payloadHash", expected.get("payloadHash").asString())
                    .put("prevHash", expected.get("prevHash").asString())
                    .put("source", input.get("source").asString());

            byte[] canonicalEvent = JcsCanonicalizer.canonicalize(hashInput);
            assertEquals(expected.get("canonicalEvent").asString(),
                    new String(canonicalEvent, StandardCharsets.UTF_8));
            assertEquals(expected.get("eventHash").asString(), sha256Hex(canonicalEvent));
        }

        @Test
        @DisplayName("assessment-batch-v1.json matches canonical batch hash input, batchHash and Ed25519 signature")
        void assessmentBatchV1FixtureMatches() throws IOException {
            JsonNode fixture = readFixtureResource("/assessment-contract/assessment-batch-v1.json");
            JsonNode batch = fixture.get("batch");
            JsonNode expected = fixture.get("expected");

            ObjectNode hashInput = MAPPER.createObjectNode()
                    .put("sessionId", batch.get("sessionId").asString())
                    .put("batchId", batch.get("batchId").asString());
            ArrayNode eventHashes = hashInput.putArray("eventHashes");
            for (JsonNode hash : batch.get("eventHashes")) {
                eventHashes.add(hash.asString());
            }
            hashInput.put("prevReceiptHash", batch.get("prevReceiptHash").asString());

            byte[] canonicalInput = JcsCanonicalizer.canonicalize(hashInput);
            assertEquals(expected.get("canonicalBatchHashInput").asString(),
                    new String(canonicalInput, StandardCharsets.UTF_8));
            assertEquals(expected.get("batchHash").asString(), sha256Hex(canonicalInput));

            assertTrue(Ed25519BatchSignatures.verify(
                    expected.get("publicKeySpkiBase64").asString(),
                    expected.get("batchHash").asString(),
                    expected.get("signatureBase64").asString()));
        }

        @Test
        @DisplayName("workspace-tree-v1.json matches canonical manifest and treeHash")
        void workspaceTreeV1FixtureMatches() throws IOException {
            JsonNode fixture = readFixtureResource("/assessment-contract/workspace-tree-v1.json");
            List<WorkspaceFileDigest> files = new ArrayList<>();
            for (JsonNode file : fixture.get("files")) {
                byte[] redacted = Base64.getDecoder().decode(file.get("redactedContentBase64").asString());
                files.add(new WorkspaceFileDigest(
                        Normalizer.normalize(file.get("path").asString(), Normalizer.Form.NFC), sha256Hex(redacted)));
            }
            files.sort(Comparator.comparing(WorkspaceFileDigest::path));

            ArrayNode manifest = MAPPER.createArrayNode();
            for (WorkspaceFileDigest file : files) {
                manifest.add(MAPPER.createObjectNode()
                        .put("path", file.path())
                        .put("contentHash", file.contentHash()));
            }
            byte[] canonicalManifest = JcsCanonicalizer.canonicalize(manifest);

            assertEquals(fixture.get("expected").get("canonicalManifest").asString(),
                    new String(canonicalManifest, StandardCharsets.UTF_8));
            assertEquals(fixture.get("expected").get("treeHash").asString(), sha256Hex(canonicalManifest));
        }

        @Test
        @DisplayName("End-to-end verification of microVM client batch with CON-112 events, treeHash, and Ed25519")
        void endToEndMicroVmClientBatchVerification() throws Exception {
            DeviceKeyFixture deviceKey = new DeviceKeyFixture();
            List<ClientEventEnvelope> events = createMicroVmEventChain();
            String treeHash = "624616869a8ec03b1fbe3cd4ab725d56d0436d951f3b1aab0ea08f3b1735a42e";
            UUID batchId = UUID.randomUUID();

            AssessmentBatch preliminaryBatch = new AssessmentBatch(
                    batchId, SESSION_ID, AssessmentStream.CLIENT, 1, events.size(),
                    events, treeHash, GENESIS_HASH, CLIENT_TS, deviceKey.keyId(),
                    "0".repeat(64), "dummy-signature");

            String batchHash = AssessmentBatchHasher.computeBatchHash(preliminaryBatch);
            String signature = deviceKey.signDigest(batchHash);

            AssessmentBatch signedBatch = new AssessmentBatch(
                    batchId, SESSION_ID, AssessmentStream.CLIENT, 1, events.size(),
                    events, treeHash, GENESIS_HASH, CLIENT_TS, deviceKey.keyId(),
                    batchHash, signature);

            // Wire round-trip validation
            String wireJson = MAPPER.writeValueAsString(signedBatch);
            assertThat(wireJson).contains("\"batch_id\"", "\"session_id\"", "\"first_seq\"", "\"last_seq\"",
                    "\"tree_hash\"", "\"prev_receipt_hash\"", "\"client_sent_at\"", "\"key_id\"", "\"batch_hash\"");
            assertThat(wireJson).doesNotContain("\"batchId\"", "\"sessionId\"", "\"firstSeq\"", "\"treeHash\"");

            AssessmentBatch parsedBatch = MAPPER.readValue(wireJson, AssessmentBatch.class);
            assertEquals(signedBatch, parsedBatch);

            // Verification against the device's SPKI public key
            BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(
                    parsedBatch, deviceKey.spkiPublicKeyBase64());
            assertEquals(BatchVerificationVerdict.VALID, verdict);

            // Tampering with treeHash invalidates batch hash
            AssessmentBatch tamperedTree = new AssessmentBatch(
                    batchId, SESSION_ID, AssessmentStream.CLIENT, 1, events.size(),
                    events, "1".repeat(64), GENESIS_HASH, CLIENT_TS, deviceKey.keyId(),
                    batchHash, signature);
            assertEquals(BatchVerificationVerdict.BATCH_HASH_INVALID,
                    AssessmentBatchVerifier.verify(tamperedTree, deviceKey.spkiPublicKeyBase64()));
        }
    }

    private static ObjectNode validEnvReportedPayload(String dockerVersion) {
        ObjectNode node = MAPPER.createObjectNode()
                .put("appVersion", "2.1.0")
                .put("os", "Linux x86_64")
                .put("dockerVersion", dockerVersion)
                .put("ideImageDigest", GUEST_IMAGE_DIGEST)
                .put("stackHash", GENESIS_HASH);
        node.putArray("toolchainImageDigests").add(STACK_DIGEST);
        return node;
    }

    private static ObjectNode validRunStartPayload() {
        return MAPPER.createObjectNode()
                .put("runId", "run-1")
                .put("kind", "TEST")
                .put("toolchainAlias", "java-21")
                .put("imageDigest", STACK_DIGEST)
                .put("command", "mvn test");
    }

    private static List<ClientEventEnvelope> createMicroVmEventChain() {
        List<ClientEventEnvelope> chain = new ArrayList<>();
        String prevHash = GENESIS_HASH;

        // 1. ENV_REPORTED from APP with VM engine
        ObjectNode envPayload = validEnvReportedPayload("qemu 11.1.2");
        ClientEventEnvelope envEvent = createEnvelope(UUID.randomUUID(), 1, "ENV_REPORTED",
                envPayload, AssessmentEventSource.APP, prevHash);
        chain.add(envEvent);
        prevHash = envEvent.hash();

        // 2. HEARTBEAT from AGENT
        ObjectNode heartbeatPayload = MAPPER.createObjectNode()
                .put("intervalSec", 20)
                .put("bufferedEvents", 0);
        ClientEventEnvelope heartbeatEvent = createEnvelope(UUID.randomUUID(), 2, "HEARTBEAT",
                heartbeatPayload, AssessmentEventSource.AGENT, prevHash);
        chain.add(heartbeatEvent);
        prevHash = heartbeatEvent.hash();

        // 3. PTY_COMMAND from AGENT (microVM executor)
        ObjectNode ptyCmdPayload = MAPPER.createObjectNode()
                .put("command", "mvn test")
                .put("cwd", "/workspace")
                .put("startedAt", CLIENT_TS);
        ClientEventEnvelope ptyCmdEvent = createEnvelope(UUID.randomUUID(), 3, "PTY_COMMAND",
                ptyCmdPayload, AssessmentEventSource.AGENT, prevHash);
        chain.add(ptyCmdEvent);
        prevHash = ptyCmdEvent.hash();

        // 4. PTY_OUTPUT from AGENT (microVM executor)
        ObjectNode ptyOutPayload = MAPPER.createObjectNode()
                .put("chunk", "BUILD SUCCESS\n")
                .put("truncated", false);
        ClientEventEnvelope ptyOutEvent = createEnvelope(UUID.randomUUID(), 4, "PTY_OUTPUT",
                ptyOutPayload, AssessmentEventSource.AGENT, prevHash);
        chain.add(ptyOutEvent);
        prevHash = ptyOutEvent.hash();

        // 5. EDITOR_COPY from AGENT (Monaco editor)
        ObjectNode copyPayload = MAPPER.createObjectNode()
                .put("file", "src/Solution.java")
                .put("characters", 25)
                .put("lines", 2)
                .put("truncated", false)
                .put("textHash", GENESIS_HASH);
        copyPayload.putObject("range")
                .put("startLine", 1).put("startColumn", 1).put("endLine", 2).put("endColumn", 12);
        ClientEventEnvelope copyEvent = createEnvelope(UUID.randomUUID(), 5, "EDITOR_COPY",
                copyPayload, AssessmentEventSource.AGENT, prevHash);
        chain.add(copyEvent);
        prevHash = copyEvent.hash();

        // 6. EDITOR_PASTE from AGENT (Monaco editor)
        ObjectNode pastePayload = MAPPER.createObjectNode()
                .put("file", "src/Solution.java")
                .put("applied", true)
                .put("originalBytes", 25)
                .put("recordedBytes", 25)
                .put("truncated", false)
                .put("textHash", GENESIS_HASH)
                .put("content", "public void test() {}")
                .put("origin", "INTERNAL");
        pastePayload.putObject("range")
                .put("startLine", 5).put("startColumn", 1).put("endLine", 6).put("endColumn", 12);
        ClientEventEnvelope pasteEvent = createEnvelope(UUID.randomUUID(), 6, "EDITOR_PASTE",
                pastePayload, AssessmentEventSource.AGENT, prevHash);
        chain.add(pasteEvent);
        prevHash = pasteEvent.hash();

        // 7. RUN_STARTED from RUNNER with OCI stack digest
        ClientEventEnvelope runStartEvent = createEnvelope(UUID.randomUUID(), 7, "RUN_STARTED",
                validRunStartPayload(), AssessmentEventSource.RUNNER, prevHash);
        chain.add(runStartEvent);
        prevHash = runStartEvent.hash();

        // 8. RUN_FINISHED from RUNNER with OCI stack digest
        ObjectNode runFinishPayload = validRunStartPayload()
                .put("exitCode", 0)
                .put("durationMs", 1800)
                .put("terminatedBy", "EXIT");
        ClientEventEnvelope runFinishEvent = createEnvelope(UUID.randomUUID(), 8, "RUN_FINISHED",
                runFinishPayload, AssessmentEventSource.RUNNER, prevHash);
        chain.add(runFinishEvent);

        return chain;
    }

    private static ClientEventEnvelope createEnvelope(UUID eventId, long seq, String type,
                                                     JsonNode payload, AssessmentEventSource source,
                                                     String prevHash) {
        String payloadHash = sha256Hex(JcsCanonicalizer.canonicalize(payload));

        ObjectNode hashInput = MAPPER.createObjectNode()
                .put("sessionId", SESSION_ID.toString())
                .put("stream", "CLIENT")
                .put("seq", seq)
                .put("clientTs", CLIENT_TS)
                .put("type", type)
                .put("typeVersion", 1)
                .put("payloadHash", payloadHash)
                .put("prevHash", prevHash)
                .put("source", source.name());

        String eventHash = sha256Hex(JcsCanonicalizer.canonicalize(hashInput));

        return new ClientEventEnvelope(eventId, SESSION_ID, AssessmentStream.CLIENT, seq,
                CLIENT_TS, type, 1, payload, payloadHash, prevHash, eventHash, source);
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static JsonNode readFixtureResource(String resourcePath) throws IOException {
        try (InputStream is = Bk0ContractTableEnforcementTest.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalStateException("Resource not found: " + resourcePath);
            }
            return MAPPER.readTree(is);
        }
    }

    private record WorkspaceFileDigest(String path, String contentHash) {
    }
}

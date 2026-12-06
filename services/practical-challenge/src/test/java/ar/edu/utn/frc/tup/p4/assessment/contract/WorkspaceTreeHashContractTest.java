package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifies the shared CON-202 workspace tree hash fixture. */
class WorkspaceTreeHashContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String FIXTURE = "/assessment-contract/workspace-tree-v1.json";

    @Test
    void computesTheSameCanonicalManifestAndTreeHashAsDesktop() throws IOException {
        JsonNode fixture = readFixture();
        List<WorkspaceFileDigest> files = new ArrayList<>();
        for (JsonNode file : fixture.get("files")) {
            byte[] redactedContent = Base64.getDecoder().decode(file.get("redactedContentBase64").asString());
            files.add(new WorkspaceFileDigest(
                    Normalizer.normalize(file.get("path").asString(), Normalizer.Form.NFC), sha256(redactedContent)));
        }
        files.sort(Comparator.comparing(WorkspaceFileDigest::path));

        ArrayNode manifest = MAPPER.createArrayNode();
        for (WorkspaceFileDigest file : files) {
            ObjectNode entry = MAPPER.createObjectNode();
            entry.put("path", file.path());
            entry.put("contentHash", file.contentHash());
            manifest.add(entry);
        }
        byte[] canonicalManifest = JcsCanonicalizer.canonicalize(manifest);

        assertEquals(fixture.get("expected").get("canonicalManifest").asString(),
                new String(canonicalManifest, StandardCharsets.UTF_8));
        assertEquals(fixture.get("expected").get("treeHash").asString(), sha256(canonicalManifest));
    }

    private JsonNode readFixture() throws IOException {
        try (InputStream fixtureStream = getClass().getResourceAsStream(FIXTURE)) {
            if (fixtureStream == null) {
                throw new IllegalStateException("Assessment contract fixture is missing: " + FIXTURE);
            }
            return MAPPER.readTree(fixtureStream);
        }
    }

    private String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }

    private record WorkspaceFileDigest(String path, String contentHash) {
    }
}

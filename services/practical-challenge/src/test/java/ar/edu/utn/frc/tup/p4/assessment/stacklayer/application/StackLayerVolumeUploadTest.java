package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StackLayerVolumeUploadTest {
    @TempDir Path root;

    @Test
    void storesTheRealSignedManifestWithoutChangingItsBytes() throws Exception {
        byte[] manifest;
        try (var input = getClass().getResourceAsStream("/assessment/stacklayer/maven-x86_64.json")) {
            manifest = input.readAllBytes();
        }
        String sha = "3ad78a5cbe2917de50134cd7f11b156764b6afac1e84f3d0bb031b155f143eca";
        Path blob = root.resolve("blobs").resolve(sha);
        Files.createDirectories(blob.getParent());
        try (RandomAccessFile file = new RandomAccessFile(blob.toFile(), "rw")) {
            file.setLength(115650560L);
        }
        StackLayerVolume volume = new StackLayerVolume(root.toString(), JsonMapper.builder().build());
        volume.putManifest("challenge-1", "token-1", "maven", "x86_64", manifest);
        assertThat(Files.readAllBytes(root.resolve("challenges/challenge-1/builds/token-1/maven/x86_64.json")))
                .isEqualTo(manifest);
        assertThat(volume.layerSha(manifest)).contains(sha);
    }

    @Test
    void rejectsInvalidManifestLayerAndSize() throws Exception {
        StackLayerVolume volume = new StackLayerVolume(root.toString(), JsonMapper.builder().build());
        String sha = "a".repeat(64);
        Path blob = root.resolve("blobs").resolve(sha);
        Files.createDirectories(blob.getParent());
        Files.write(blob, new byte[5]);
        for (String manifest : new String[] {"null", "[]", "{}", "{\"layer\":{\"sha256\":\"bad\",\"size\":5}}",
                "{\"layer\":{\"sha256\":\"" + sha + "\",\"size\":4}}",
                "{\"layer\":{\"sha256\":\"" + sha + "\",\"size\":-1}}",
                "{\"layer\":{\"sha256\":\"" + sha + "\",\"size\":5.0}}",
                "{\"layer\":{\"sha256\":\"" + sha + "\",\"size\":9223372036854775808}}"}) {
            assertThatThrownBy(() -> volume.putManifest("challenge-1", "token-1", "maven", "x86_64",
                    manifest.getBytes(StandardCharsets.UTF_8))).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void storesBlobIdempotentlyAndManifestOnlyAfterBlob() throws Exception {
        byte[] content = "layer bytes".getBytes();
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        StackLayerVolume volume = new StackLayerVolume(root.toString(), JsonMapper.builder().build());
        volume.putBlob(sha, content.length, 100, new ByteArrayInputStream(content));
        byte[] manifest = ("{\"schema\":1,\"stackId\":\"test\",\"version\":\"1\",\"arch\":\"aarch64\","
                + "\"layer\":{\"sha256\":\"" + sha + "\",\"size\":" + content.length
                + "},\"images\":[],\"keyId\":\"k\",\"signature\":\"s\"}").getBytes();
        volume.putManifest("challenge-1", "token-1", "node.v1", "aarch64", manifest);
        volume.putBlob(sha, content.length, 100, new ByteArrayInputStream("different!!".getBytes()));
        assertThat(Files.readAllBytes(root.resolve("blobs").resolve(sha))).isEqualTo(content);
        assertThat(Files.readAllBytes(root.resolve("challenges/challenge-1/builds/token-1/node.v1/aarch64.json")))
                .isEqualTo(manifest);
        try (var files = Files.list(root.resolve("blobs"))) {
            assertThat(files.map(path -> path.getFileName().toString()).toList()).containsExactly(sha);
        }
    }

    @Test
    void rejectsOversizeDigestMismatchTraversalAndManifestWithoutBlob() throws Exception {
        StackLayerVolume volume = new StackLayerVolume(root.toString(), JsonMapper.builder().build());
        byte[] data = "bytes".getBytes();
        assertThatThrownBy(() -> volume.putBlob("a".repeat(64), data.length, 2,
                new ByteArrayInputStream(data))).isInstanceOf(StackLayerVolume.UploadTooLargeException.class);
        assertThatThrownBy(() -> volume.putBlob("a".repeat(64), data.length, 100,
                new ByteArrayInputStream(data))).isInstanceOf(StackLayerVolume.DigestMismatchException.class);
        assertThatThrownBy(() -> volume.putBlob("../" + "a".repeat(61), data.length, 100,
                new ByteArrayInputStream(data))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> volume.putManifest("challenge-1", "token-1", "../../bad", "aarch64", "{}".getBytes()))
                .isInstanceOf(IllegalArgumentException.class);
        String absentSha = "b".repeat(64);
        String manifest = "{\"schema\":1,\"stackId\":\"test\",\"version\":\"1\","
                + "\"arch\":\"aarch64\",\"layer\":{\"sha256\":\"" + absentSha
                + "\",\"size\":5},\"images\":[],\"keyId\":\"k\",\"signature\":\"s\"}";
        assertThatThrownBy(() -> volume.putManifest("challenge-1", "token-1", "node", "aarch64", manifest.getBytes()))
                .isInstanceOf(StackLayerVolume.MissingBlobException.class);
        try (var files = Files.list(root.resolve("blobs"))) {
            assertThat(files.toList()).isEmpty();
        }
    }
}

package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Read access to the stack-layer volume:
 * <ul>
 *   <li>{@code manifests/<arch>.json}: the v1 Maven manifest;</li>
 *   <li>{@code manifests/<family>/<arch>.json}: the base layer of each toolchain;</li>
 *   <li>{@code challenges/<challengeId>/manifests/<family>/<arch>.json}: a challenge's own layer, warmed
 *       with its template's dependencies;</li>
 *   <li>{@code blobs/<sha256>}: every layer those manifests name.</li>
 * </ul>
 * Every path is resolved under the root and every name is checked, so a crafted name never leaves it.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class StackLayerVolume {

    /** Allowed toolchain alias, the same rule the session stack applies to {@code toolchain-alias}. */
    static final Pattern ALIAS_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,31}$");

    /** Toolchain the v1 manifest served, and the one a session without a stack snapshot gets. */
    static final String LEGACY_FAMILY = "maven";

    /** Allowed challenge id in a path: the 36-character ids the challenges use. */
    private static final Pattern CHALLENGE_PATTERN = Pattern.compile("^[A-Za-z0-9-]{1,36}$");

    /** Directory of the manifests under the root and under each challenge. */
    private static final String MANIFESTS = "manifests";

    /** Extension of a manifest file. */
    private static final String JSON = ".json";

    /** Normalized absolute root of the volume. */
    private final Path root;

    /** JSON mapper for reading the layer a manifest names; null when only manifests are looked up. */
    private final JsonMapper jsonMapper;

    /** Valid SHA-256 digest for an uploaded blob. */
    private static final Pattern SHA_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
    /** Valid alias for an uploaded manifest. */
    private static final Pattern UPLOAD_ALIAS = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");

    /** Buffer size for streaming blob uploads. */
    private static final int UPLOAD_BUFFER_SIZE = 65536;

    /**
     * Opens the volume.
     * @param configuredRoot the configured root path
     * @param manifestReader the mapper that reads stored manifests, or null when no blob is resolved
     */
    StackLayerVolume(String configuredRoot, JsonMapper manifestReader) {
        this.root = Paths.get(configuredRoot).toAbsolutePath().normalize();
        this.jsonMapper = manifestReader == null ? JsonMapper.builder().build() : manifestReader;
    }

    void putBlob(String sha, long contentLength, long maxBytes, InputStream body) throws IOException {
        if (!SHA_PATTERN.matcher(sha).matches() || contentLength < 0) {
            throw new IllegalArgumentException();
        }
        if (contentLength > maxBytes) {
            throw new UploadTooLargeException();
        }
        Path dir = root.resolve("blobs");
        Files.createDirectories(dir);
        Path destination = dir.resolve(sha);
        if (Files.isRegularFile(destination) && Files.size(destination) == contentLength) {
            return;
        }
        Path temp = dir.resolve(".upload-" + UUID.randomUUID());
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long count = 0;
            try (OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[UPLOAD_BUFFER_SIZE];
                int read = body.read(buffer);
                while (read != -1) {
                    count += read;
                    if (count > maxBytes || count > contentLength) {
                        throw new UploadTooLargeException();
                    }
                    digest.update(buffer, 0, read);
                    out.write(buffer, 0, read);
                    read = body.read(buffer);
                }
            }
            if (count != contentLength) {
                throw new IOException("Invalid content length");
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(sha)) {
                throw new DigestMismatchException();
            }
            atomicMove(temp, destination);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void putManifest(String challengeId, String claimToken, String alias, String arch, byte[] bytes) throws IOException {
        if (!CHALLENGE_PATTERN.matcher(challengeId).matches() || !CHALLENGE_PATTERN.matcher(claimToken).matches()
                || !UPLOAD_ALIAS.matcher(alias).matches()
                || !("aarch64".equals(arch) || "x86_64".equals(arch))) {
            throw new IllegalArgumentException();
        }
        JsonNode parsed;
        try {
            parsed = jsonMapper.readTree(bytes);
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException(failure);
        }
        if (parsed == null || !parsed.isObject()) {
            throw new IllegalArgumentException();
        }
        JsonNode sha = parsed.path("layer").path("sha256");
        JsonNode size = parsed.path("layer").path("size");
        if (!sha.isString() || !SHA_PATTERN.matcher(sha.asString()).matches()
                || !size.isIntegralNumber() || !size.canConvertToLong() || size.asLong() < 0) {
            throw new IllegalArgumentException();
        }
        Path blob = root.resolve("blobs").resolve(sha.asString());
        if (!Files.isRegularFile(blob)) {
            throw new MissingBlobException();
        }
        if (Files.size(blob) != size.asLong()) {
            throw new IllegalArgumentException();
        }
        Path target = claimDirectory(challengeId, claimToken).resolve(alias).resolve(arch + JSON);
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.write(part, bytes);
            atomicMove(part, target);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private Path claimDirectory(String challengeId, String claimToken) {
        return root.resolve("challenges").resolve(challengeId).resolve("builds").resolve(claimToken);
    }

    Optional<byte[]> stagedManifest(String challengeId, String claimToken, String alias, String arch) {
        if (!CHALLENGE_PATTERN.matcher(challengeId).matches() || !CHALLENGE_PATTERN.matcher(claimToken).matches()) {
            return Optional.empty();
        }
        return read(claimDirectory(challengeId, claimToken).resolve(alias).resolve(arch + JSON).normalize());
    }

    void publishClaim(String challengeId, String claimToken, List<String> aliases, List<String> arches) throws IOException {
        if (!CHALLENGE_PATTERN.matcher(challengeId).matches() || !CHALLENGE_PATTERN.matcher(claimToken).matches()) {
            throw new IllegalArgumentException();
        }
        Path dir = root.resolve("challenges").resolve(challengeId);
        String release = UUID.randomUUID().toString();
        Path releaseDir = dir.resolve("releases").resolve(release);
        for (String alias : aliases) {
            if (!UPLOAD_ALIAS.matcher(alias).matches()) {
                throw new IllegalArgumentException();
            }
            Files.createDirectories(releaseDir.resolve(alias));
            for (String arch : arches) {
                Files.copy(claimDirectory(challengeId, claimToken).resolve(alias).resolve(arch + JSON),
                        releaseDir.resolve(alias).resolve(arch + JSON));
            }
        }
        Path temp = dir.resolve(".published-" + UUID.randomUUID());
        try {
            Files.writeString(temp, release);
            atomicMove(temp, dir.resolve("published"));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void atomicMove(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            throw new IOException("Atomic move unavailable", unsupported);
        }
    }

    /** An upload exceeds its declared or configured size. */
    public static class UploadTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /** An uploaded blob does not match its expected digest. */
    public static class DigestMismatchException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /** A manifest refers to an absent blob. */
    public static class MissingBlobException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /**
     * Reads the v1 manifest of an architecture.
     * @param arch the architecture
     * @return the stored bytes, or empty when there is none
     */
    Optional<byte[]> legacyManifest(String arch) {
        return read(root.resolve(MANIFESTS).resolve(arch + JSON).normalize());
    }

    /**
     * Reads the base manifest of one toolchain. Maven also reads the v1 file, so a volume published
     * before the per-toolchain layout keeps working.
     * @param family the toolchain alias
     * @param arch the architecture
     * @return the stored bytes, or empty when none is published
     */
    Optional<byte[]> manifestOf(String family, String arch) {
        Optional<byte[]> manifest = read(root.resolve(MANIFESTS).resolve(family).resolve(arch + JSON).normalize());
        if (manifest.isEmpty() && LEGACY_FAMILY.equals(family)) {
            return legacyManifest(arch);
        }
        return manifest;
    }

    /**
     * Reads a challenge's own manifest of one toolchain.
     * @param challengeId the challenge
     * @param family the toolchain alias
     * @param arch the architecture
     * @return the stored bytes, or empty when the challenge has no layer of its own
     */
    Optional<byte[]> challengeManifest(String challengeId, String family, String arch) {
        if (challengeId == null || !CHALLENGE_PATTERN.matcher(challengeId).matches()) {
            return Optional.empty();
        }
        Path dir = root.resolve("challenges").resolve(challengeId);
        Path pointer = dir.resolve("published");
        if (Files.exists(pointer)) {
            try {
                String release = Files.readString(pointer);
                if (!CHALLENGE_PATTERN.matcher(release).matches()) {
                    return Optional.empty();
                }
                return read(dir.resolve("releases").resolve(release).resolve(family).resolve(arch + JSON).normalize());
            } catch (IOException failure) {
                log.error("Cannot read published stack layer claim", failure);
                return Optional.empty();
            }
        }
        return read(dir.resolve(MANIFESTS).resolve(family).resolve(arch + JSON).normalize());
    }

    /**
     * The manifest a session gets for one toolchain: the challenge's own layer, else the base one.
     * @param challengeId the session's challenge, or null when unknown
     * @param family the toolchain alias
     * @param arch the architecture
     * @return the stored bytes, or empty when neither is published
     */
    Optional<byte[]> sessionManifest(String challengeId, String family, String arch) {
        Optional<byte[]> own = challengeManifest(challengeId, family, arch);
        return own.isPresent() ? own : manifestOf(family, arch);
    }

    /**
     * The layer digest a stored manifest names.
     * @param manifest the stored manifest bytes
     * @return the digest, or empty when the manifest cannot be read
     */
    Optional<String> layerSha(byte[] manifest) {
        try {
            // Only the digest is read: the v1 record does not describe the v2 manifests the layer builder writes.
            JsonNode sha = jsonMapper.readTree(manifest).path("layer").path("sha256");
            return sha.isString() ? Optional.of(sha.asString()) : Optional.empty();
        } catch (RuntimeException unreadable) {
            log.warn("A stored stack manifest cannot be read", unreadable);
            return Optional.empty();
        }
    }

    /**
     * Locates a blob file.
     * @param sha256 the blob digest, already validated
     * @return the blob file, or empty when absent
     */
    Optional<Path> blob(String sha256) {
        Path blobPath = root.resolve("blobs").resolve(sha256).normalize();
        if (!blobPath.startsWith(root) || !Files.isRegularFile(blobPath)) {
            return Optional.empty();
        }
        return Optional.of(blobPath);
    }

    private Optional<byte[]> read(Path manifestPath) {
        if (!manifestPath.startsWith(root) || !Files.isRegularFile(manifestPath)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(manifestPath));
        } catch (IOException e) {
            log.error("Failed to read manifest file at {}", manifestPath, e);
            return Optional.empty();
        }
    }
}

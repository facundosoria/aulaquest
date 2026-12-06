package com.utn.socialnotifications.chat.audio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Filesystem storage for chat audio. The deployment mounts a persistent volume at the configured path.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class LocalAudioStorage implements AudioStorage {

    /** Length of shard prefix characters needed for two levels of sharding. */
    private static final int SHARD_PREFIX_LENGTH = 4;

    /** Length of one shard level directory name in characters. */
    private static final int SHARD_LEVEL_LENGTH = 2;

    /** Directory where the files live. */
    private final Path root;

    /**
     * Creates the storage.
     *
     * @param storagePath configured directory.
     */
    public LocalAudioStorage(@Value("${app.chat.audio.storage-path:./.local/chat-audio}") final String storagePath) {
        this.root = Path.of(storagePath).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not create the chat audio directory " + root, ex);
        }
    }

    @Override
    public String store(final UUID attachmentId, final MultipartFile file) {
        final String extension = extensionOf(file);
        final String idStr = attachmentId.toString().replace("-", "").toLowerCase(Locale.ROOT);
        final String firstLevel = idStr.substring(0, SHARD_LEVEL_LENGTH);
        final String secondLevel = idStr.substring(SHARD_LEVEL_LENGTH, SHARD_PREFIX_LENGTH);
        final String relativeKey = firstLevel + "/" + secondLevel + "/" + attachmentId + extension;
        final Path shardDir = root.resolve(firstLevel).resolve(secondLevel).normalize();
        final Path target = shardDir.resolve(attachmentId + extension).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("Invalid audio storage key");
        }
        try {
            Files.createDirectories(shardDir);
            try (InputStream input = file.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
                return relativeKey;
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not store the chat audio file", ex);
        }
    }

    @Override
    public Resource load(final String storageKey) {
        if (!isSafe(storageKey)) {
            throw new IllegalArgumentException("Invalid audio storage key");
        }
        final Path target = resolveExistingPath(storageKey);
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            throw new AudioFileNotFoundException();
        }
        return new FileSystemResource(target);
    }

    @Override
    public void delete(final String storageKey) {
        if (!isSafe(storageKey)) {
            throw new IllegalArgumentException("Invalid audio storage key");
        }
        final Path direct = root.resolve(storageKey).normalize();
        if (!direct.startsWith(root)) {
            throw new IllegalArgumentException("Invalid audio storage key");
        }
        try {
            if (Files.isDirectory(direct)) {
                Files.deleteIfExists(direct);
                return;
            }
            Files.deleteIfExists(direct);
            final String filename = Path.of(storageKey).getFileName() != null
                    ? Path.of(storageKey).getFileName().toString() : storageKey;
            final Path sharded = deriveShardedPath(filename);
            if (sharded != null && !sharded.equals(direct)) {
                Files.deleteIfExists(sharded);
            }
            final Path flat = root.resolve(filename).normalize();
            if (!flat.equals(direct)) {
                Files.deleteIfExists(flat);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not delete the chat audio file", ex);
        }
    }

    @Override
    public Stream<String> streamKeys() {
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("Could not list the chat audio directory " + root);
        }
        try {
            return Files.walk(root)
                    .filter(Files::isRegularFile)
                    .map(path -> root.relativize(path).toString().replace('\\', '/'));
        } catch (IOException ex) {
            throw new IllegalStateException("Could not list the chat audio directory " + root, ex);
        }
    }

    @Override
    public List<String> listKeys() {
        try (Stream<String> keys = streamKeys()) {
            return keys.toList();
        }
    }

    @Override
    public Instant lastModified(final String storageKey) {
        if (!isSafe(storageKey)) {
            throw new IllegalArgumentException("Invalid audio storage key");
        }
        try {
            final Path target = resolveExistingPath(storageKey);
            return Files.getLastModifiedTime(target).toInstant();
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the chat audio timestamp", ex);
        }
    }

    private Path resolveExistingPath(final String storageKey) {
        final Path direct = root.resolve(storageKey).normalize();
        if (!direct.startsWith(root)) {
            throw new IllegalArgumentException("Invalid audio storage key");
        }
        final String filename = Path.of(storageKey).getFileName() != null
                ? Path.of(storageKey).getFileName().toString() : storageKey;
        final Path sharded = deriveShardedPath(filename);
        if (sharded != null && Files.isRegularFile(sharded)) {
            return sharded;
        }
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        final Path flat = root.resolve(filename).normalize();
        if (Files.isRegularFile(flat)) {
            return flat;
        }
        return direct;
    }

    private Path deriveShardedPath(final String filename) {
        if (filename == null || filename.length() < SHARD_PREFIX_LENGTH) {
            return null;
        }
        final String clean = filename.replace("-", "").toLowerCase(Locale.ROOT);
        if (clean.length() < SHARD_PREFIX_LENGTH) {
            return null;
        }
        final String first = clean.substring(0, SHARD_LEVEL_LENGTH);
        final String second = clean.substring(SHARD_LEVEL_LENGTH, SHARD_PREFIX_LENGTH);
        if (!isHex(first) || !isHex(second)) {
            return null;
        }
        final Path shardDir = root.resolve(first).resolve(second).normalize();
        final Path target = shardDir.resolve(filename).normalize();
        if (!target.startsWith(root)) {
            return null;
        }
        return target;
    }

    private static boolean isHex(final String str) {
        for (int i = 0; i < str.length(); i++) {
            final char c = str.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    private static String extensionOf(final MultipartFile file) {
        final String filename = file.getOriginalFilename();
        final String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (name.endsWith(".webm")) {
            return ".webm";
        }
        if (name.endsWith(".ogg")) {
            return ".ogg";
        }
        final String mime = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (mime.startsWith("audio/webm") || mime.startsWith("video/webm")) {
            return ".webm";
        }
        if (mime.startsWith("audio/ogg") || mime.startsWith("application/ogg")) {
            return ".ogg";
        }
        throw new IllegalArgumentException("Only .webm and .ogg audio files are accepted");
    }

    /**
     * Returns whether a key is safe to look up.
     *
     * @param storageKey key.
     * @return true when it does not escape the root.
     */
    public boolean isSafe(final String storageKey) {
        return storageKey != null && root.resolve(storageKey).normalize().startsWith(root);
    }
}

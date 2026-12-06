package com.utn.socialnotifications.chat.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class LocalAudioStorageTest {

    @TempDir
    Path directory;

    @Test
    void storesAndLoadsAWebmFile() throws Exception {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final byte[] content = new byte[] {1, 2, 3, 4};
        final MockMultipartFile file = new MockMultipartFile("file", "nota.webm", "audio/webm", content);

        final String key = storage.store(UUID.randomUUID(), file);

        assertTrue(key.endsWith(".webm"));
        assertArrayEquals(content, storage.load(key).getInputStream().readAllBytes());
        storage.delete(key);
        assertThrows(AudioFileNotFoundException.class, () -> storage.load(key));
    }

    @Test
    void derivesTheExtensionFromTheMimeTypeWhenTheFilenameHasNone() {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final MockMultipartFile file = new MockMultipartFile("file", "recording", "audio/webm;codecs=opus",
                new byte[] {1});

        final String key = storage.store(UUID.randomUUID(), file);

        assertTrue(key.endsWith(".webm"));
    }

    @Test
    void rejectsAnUnknownExtension() {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final MockMultipartFile file = new MockMultipartFile("file", "nota.mp3", "audio/mpeg",
                new byte[] {1});

        assertThrows(IllegalArgumentException.class, () -> storage.store(UUID.randomUUID(), file));
    }

    @Test
    void storesInHierarchicalShardedDirectories() throws Exception {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final UUID attachmentId = UUID.fromString("ab12c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");
        final byte[] content = new byte[] {9, 8, 7};
        final MockMultipartFile file = new MockMultipartFile("file", "test.webm", "audio/webm", content);

        final String key = storage.store(attachmentId, file);

        assertThat(key).isEqualTo("ab/12/ab12c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d.webm");
        assertThat(directory.resolve("ab").resolve("12").resolve(attachmentId + ".webm")).exists();
        assertThat(storage.load(key).getInputStream().readAllBytes()).isEqualTo(content);
    }

    @Test
    void backwardCompatibilityLoadsAndDeletesLegacyFlatFile() throws Exception {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final UUID attachmentId = UUID.fromString("cd345678-1234-1234-1234-123456789abc");
        final String legacyKey = attachmentId + ".ogg";
        final byte[] content = new byte[] {5, 6, 7, 8};
        Files.write(directory.resolve(legacyKey), content);

        assertThat(storage.load(legacyKey).getInputStream().readAllBytes()).isEqualTo(content);

        storage.delete(legacyKey);
        assertThat(directory.resolve(legacyKey)).doesNotExist();
        assertThrows(AudioFileNotFoundException.class, () -> storage.load(legacyKey));
    }

    @Test
    void transparentResolutionFindsShardedFileWhenQueriedWithLegacyFlatKey() throws Exception {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final UUID attachmentId = UUID.fromString("ef567890-1234-1234-1234-123456789abc");
        final byte[] content = new byte[] {1, 3, 5, 7};
        final MockMultipartFile file = new MockMultipartFile("file", "audio.webm", "audio/webm", content);

        final String shardedKey = storage.store(attachmentId, file);
        final String flatKey = attachmentId + ".webm";

        assertThat(storage.load(flatKey).getInputStream().readAllBytes()).isEqualTo(content);

        storage.delete(flatKey);
        assertThrows(AudioFileNotFoundException.class, () -> storage.load(shardedKey));
        assertThrows(AudioFileNotFoundException.class, () -> storage.load(flatKey));
    }
}

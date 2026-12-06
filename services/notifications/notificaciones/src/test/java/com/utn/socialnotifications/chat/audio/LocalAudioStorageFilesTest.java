package com.utn.socialnotifications.chat.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

/** The files behind voice notes: kept under one folder, listed, dated and deleted by key. */
class LocalAudioStorageFilesTest {

    @TempDir
    Path directory;

    @Test
    void anOggFileKeepsItsExtensionFromTheNameOrTheType() {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());

        assertThat(storage.store(UUID.randomUUID(), file("nota.OGG", null))).endsWith(".ogg");
        assertThat(storage.store(UUID.randomUUID(), file(null, "application/ogg"))).endsWith(".ogg");
        assertThat(storage.store(UUID.randomUUID(), file("x", "video/webm"))).endsWith(".webm");
    }

    @Test
    void listsDatesAndDeletesWhatItKeeps() throws IOException {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final String key = storage.store(UUID.randomUUID(), file("a.webm", "audio/webm"));
        Files.createDirectory(directory.resolve("sub"));
        final Instant when = Instant.parse("2026-10-01T00:00:00Z");
        Files.setLastModifiedTime(directory.resolve(key), FileTime.from(when));

        assertThat(storage.listKeys()).containsExactly(key);
        assertThat(storage.lastModified(key)).isEqualTo(when);

        storage.delete(key);
        storage.delete(key);
        assertThat(storage.listKeys()).isEmpty();
    }

    @Test
    void aKeyThatLeavesTheFolderIsRefused() {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());

        assertThat(storage.isSafe("../x.webm")).isFalse();
        assertThat(storage.isSafe(null)).isFalse();
        assertThrows(IllegalArgumentException.class, () -> storage.load("../x.webm"));
        assertThrows(IllegalArgumentException.class, () -> storage.delete("../x.webm"));
        assertThrows(IllegalArgumentException.class, () -> storage.lastModified("../x.webm"));
    }

    @Test
    void aMissingFileIsNotFoundOrHasNoDate() {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());

        assertThrows(AudioFileNotFoundException.class, () -> storage.load("missing.webm"));
        assertThrows(IllegalStateException.class, () -> storage.lastModified("missing.webm"));
    }

    @Test
    void anUploadThatCannotBeReadIsNotStored() {
        final LocalAudioStorage storage = new LocalAudioStorage(directory.toString());
        final MockMultipartFile broken = new MockMultipartFile("file", "a.webm", "audio/webm", new byte[1]) {
            @Override
            public InputStream getInputStream() throws IOException {
                throw new IOException("gone");
            }
        };

        assertThrows(IllegalStateException.class, () -> storage.store(UUID.randomUUID(), broken));
    }

    @Test
    void aFolderThatCannotBeCreatedStopsTheStart() throws IOException {
        final Path file = Files.createFile(directory.resolve("taken"));

        assertThrows(IllegalStateException.class, () -> new LocalAudioStorage(file.resolve("audio").toString()));
    }

    @Test
    void aFolderThatVanishesCannotBeListed() throws IOException {
        final Path folder = directory.resolve("audio");
        final LocalAudioStorage storage = new LocalAudioStorage(folder.toString());
        Files.delete(folder);
        Files.createFile(folder);

        assertThrows(IllegalStateException.class, storage::listKeys);
    }

    @Test
    void anEntryThatCannotBeDeletedIsReported() throws IOException {
        final Path folder = directory.resolve("audio");
        final LocalAudioStorage storage = new LocalAudioStorage(folder.toString());
        final Path entry = Files.createDirectories(folder.resolve("x/y.webm"));
        Files.createFile(entry.resolve("inside"));

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> storage.delete("x/y.webm"));
        assertThat(error).hasCauseInstanceOf(DirectoryNotEmptyException.class);
        assertThat(entry.resolve("inside")).exists();
    }

    private static MockMultipartFile file(final String name, final String type) {
        return new MockMultipartFile("file", name, type, new byte[] {1, 2});
    }
}

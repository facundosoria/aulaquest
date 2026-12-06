package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient.ArchiveReader;
import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient.ArchiveVersion;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.configs.GitHubArchiveProperties;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** The files of a private repository are stored once, the ones the page can show and nothing else. */
class PrivateRepositoryCacheTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String PREFIX = "repositories/utn/tp-privado/" + SHA + "/";

    private static final String ROOT = "utn-tp-privado-0123456/";

    private static final GitHubToken TOKEN = new GitHubToken("github_pat_" + "a".repeat(40));

    private GitHubArchiveClient archives;

    private ObjectStorageService storage;

    @BeforeEach
    void setUp() {
        archives = mock(GitHubArchiveClient.class);
        storage = mock(ObjectStorageService.class);
    }

    @Test
    void storesTheFilesOfTheSavedTreeUnderTheCommit() throws IOException {
        archive(Map.of(ROOT + "README.md", "# Hola", ROOT + "src/Main.java", "class Main {}"));

        cache(1024, 1024).fill(snapshot(file("README.md", 6L), dir("src"), file("src/Main.java", 13L)), TOKEN);

        verify(storage).put(eq(PREFIX + "README.md"), eq(bytes("# Hola")), anyString());
        verify(storage).put(eq(PREFIX + "src/Main.java"), eq(bytes("class Main {}")), anyString());
        verify(archives).read(eq(new ArchiveVersion("utn", "tp-privado", SHA)), eq(TOKEN), any());
    }

    @Test
    void skipsFilesOutsideTheTreeAndFilesTooLargeToShow() throws IOException {
        archive(Map.of(ROOT + "README.md", "# Hola", ROOT + "big.bin", "0123456789", ROOT + "extra.txt", "x"));

        cache(8, 1024).fill(snapshot(file("README.md", 6L), file("big.bin", null)), TOKEN);

        verify(storage).put(eq(PREFIX + "README.md"), any(), anyString());
        verify(storage, never()).put(eq(PREFIX + "big.bin"), any(), anyString());
        verify(storage, never()).put(eq(PREFIX + "extra.txt"), any(), anyString());
    }

    @Test
    void aRepositoryThatUnpacksPastTheLimitIsTooLarge() throws IOException {
        archive(Map.of(ROOT + "a.txt", "aaaa", ROOT + "b.txt", "bbbb"));

        assertThatThrownBy(() -> cache(1024, 6).fill(snapshot(file("a.txt", 4L), file("b.txt", 4L)), TOKEN))
                .isInstanceOfSatisfying(GitHubRepositoryException.class,
                        e -> assertThat(e.getReason()).isEqualTo(GitHubRepositoryException.Reason.TOO_LARGE));
    }

    @Test
    void aStorageThatFailsFailsTheRequest() throws IOException {
        archive(Map.of(ROOT + "README.md", "# Hola"));
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .when(storage).put(anyString(), any(), anyString());

        assertThatThrownBy(() -> cache(1024, 1024).fill(snapshot(file("README.md", 6L)), TOKEN))
                .isInstanceOf(ResponseStatusException.class);
    }

    private PrivateRepositoryCache cache(long maxFileBytes, long maxBytes) {
        return new PrivateRepositoryCache(archives, storage,
                new GitHubRepositoryProperties("https://api.github.test", null, null, null, null, maxFileBytes, null),
                new GitHubArchiveProperties(maxBytes, null, 2));
    }

    private void archive(Map<String, String> files) throws IOException {
        byte[] zip = zip(new LinkedHashMap<>(files));
        doAnswer(call -> {
            call.<ArchiveReader>getArgument(2).read(new ByteArrayInputStream(zip));
            return null;
        }).when(archives).read(any(), any(), any());
    }

    private static RepositorySnapshot snapshot(GitHubTree.Entry... entries) {
        return new RepositorySnapshot(new RepositoryVersion("utn", "tp-privado", "main", SHA, null, false, true),
                List.of(entries));
    }

    private static GitHubTree.Entry file(String path, Long size) {
        return new GitHubTree.Entry(path, false, size);
    }

    private static GitHubTree.Entry dir(String path) {
        return new GitHubTree.Entry(path, true, null);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] zip(Map<String, String> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            zip.putNextEntry(new java.util.zip.ZipEntry(ROOT));
            zip.closeEntry();
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(file.getKey()));
                zip.write(bytes(file.getValue()));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}

package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSecretStoreTest {

    @Test
    void readsSecretFromMountedFile(@TempDir Path tempDir) throws IOException {
        Path secretFile = tempDir.resolve("secret.txt");
        Files.writeString(secretFile, "mounted-secret", StandardCharsets.UTF_8);
        FileSecretStore store = new FileSecretStore();

        assertThat(store.read(secretFile.toString())).contains("mounted-secret");
    }

    @Test
    void stripsTheFilePrefixBeforeReadingThePath(@TempDir Path tempDir) throws IOException {
        Path secretFile = tempDir.resolve("secret.pem");
        Files.writeString(secretFile, "prefixed-secret", StandardCharsets.UTF_8);
        FileSecretStore store = new FileSecretStore();

        assertThat(store.read("file:" + secretFile)).contains("prefixed-secret");
    }

    @Test
    void normalizesEscapedNewlinesFromMountedFile(@TempDir Path tempDir) throws IOException {
        Path secretFile = tempDir.resolve("secret.pem");
        Files.writeString(secretFile, "pem\\nkey\\r\\nend", StandardCharsets.UTF_8);
        FileSecretStore store = new FileSecretStore();

        assertThat(store.read(secretFile.toString())).contains("pem\nkey\nend");
    }

    @Test
    void returnsEmptyForBlankReference() {
        FileSecretStore store = new FileSecretStore();

        assertThat(store.read(" ")).isEmpty();
    }

    @Test
    void returnsEmptyForNullReference() {
        FileSecretStore store = new FileSecretStore();

        assertThat(store.read(null)).isEmpty();
    }

    @Test
    void raisesWorkspaceExceptionWhenFileIsMissing() {
        FileSecretStore store = new FileSecretStore();

        assertThatThrownBy(() -> store.read("does/not/exist/secret.txt"))
                .isInstanceOf(WorkspaceException.class)
                .hasMessageNotContaining("does/not/exist");
    }
}

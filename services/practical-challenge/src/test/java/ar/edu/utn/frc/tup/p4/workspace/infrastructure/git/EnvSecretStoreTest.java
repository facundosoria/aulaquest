package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class EnvSecretStoreTest {

    @Test
    void normalizesEscapedNewlines() {
        String normalized = SecretValues.normalizeNewlines("line-one\\nline-two\\r\\nline-three");

        assertThat(normalized).isEqualTo("line-one\nline-two\nline-three");
    }

    @Test
    void normalizesNullToNull() {
        assertThat(SecretValues.normalizeNewlines(null)).isNull();
    }

    @Test
    void readsInlineValue() {
        EnvSecretStore store = new EnvSecretStore();

        assertThat(store.read("inline:token-value")).contains("token-value");
    }

    @Test
    void normalizesEscapedNewlinesOfAnInlineValue() {
        EnvSecretStore store = new EnvSecretStore();

        assertThat(store.read("inline:pem\\nkey\\r\\nend")).contains("pem\nkey\nend");
    }

    @Test
    void readsEnvironmentVariable() {
        Function<String, String> environment = name -> "GIT_TOKEN".equals(name) ? "env-token" : null;
        EnvSecretStore store = new EnvSecretStore(environment);

        assertThat(store.read("env:GIT_TOKEN")).contains("env-token");
    }

    @Test
    void normalizesEscapedNewlinesOfAnEnvironmentVariable() {
        Function<String, String> environment = name -> "GIT_KEY".equals(name) ? "pem\\nkey" : null;
        EnvSecretStore store = new EnvSecretStore(environment);

        assertThat(store.read("env:GIT_KEY")).contains("pem\nkey");
    }

    @Test
    void readsFile(@TempDir Path tempDir) throws IOException {
        Path secretFile = tempDir.resolve("secret.pem");
        Files.writeString(secretFile, "pem\\ncontent", StandardCharsets.UTF_8);
        EnvSecretStore store = new EnvSecretStore();

        assertThat(store.read("file:" + secretFile)).contains("pem\ncontent");
    }

    @Test
    void returnsEmptyForBlankReference() {
        EnvSecretStore store = new EnvSecretStore();

        assertThat(store.read("  ")).isEmpty();
    }

    @Test
    void returnsEmptyForNullReference() {
        EnvSecretStore store = new EnvSecretStore();

        assertThat(store.read(null)).isEmpty();
    }

    @Test
    void resolvesABareEnvironmentVariableName() {
        Function<String, String> environment = name -> "GIT_TOKEN".equals(name) ? "bare-token" : null;
        EnvSecretStore store = new EnvSecretStore(environment);

        assertThat(store.read("GIT_TOKEN")).contains("bare-token");
    }

    @Test
    void returnsEmptyWhenEnvironmentVariableIsMissing() {
        EnvSecretStore store = new EnvSecretStore(name -> null);

        assertThat(store.read("env:MISSING")).isEmpty();
    }
}

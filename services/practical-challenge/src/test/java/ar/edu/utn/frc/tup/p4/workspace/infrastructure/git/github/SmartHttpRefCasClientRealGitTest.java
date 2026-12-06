package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real {@code git receive-pack --stateless-rpc} verification of the exact web
 * ref update. It proves a force-back to an ancestor of the prepared candidate
 * or an advanced head cannot be overwritten, unlike a non-forced REST patch.
 */
class SmartHttpRefCasClientRealGitTest {

    @TempDir
    Path temp;

    private Path bare;
    private Path work;
    private HttpServer server;
    private SmartHttpRefCasClient client;
    private String c1;
    private String c2;
    private String c3;

    @BeforeEach
    void setUp() throws Exception {
        bare = temp.resolve("repo.git");
        work = temp.resolve("work");
        git(temp, "init", "--bare", bare.toString());
        // HEAD follows init.defaultBranch; deleting "main" must not depend on the machine's setting
        git(bare, "symbolic-ref", "HEAD", "refs/heads/unborn-default");
        git(temp, "init", work.toString());
        git(work, "config", "user.name", "Test");
        git(work, "config", "user.email", "test@example.edu");
        c1 = commit("one");
        git(work, "push", bare.toString(), "HEAD:refs/heads/main");
        c2 = commit("two");
        git(work, "push", bare.toString(), "HEAD:refs/heads/main");
        c3 = commit("three");
        git(work, "push", bare.toString(), "HEAD:refs/heads/candidate");
        git(bare, "update-ref", "-d", "refs/heads/candidate");

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] request = exchange.getRequestBody().readAllBytes();
            Process process = new ProcessBuilder("git", "receive-pack", "--stateless-rpc", bare.toString())
                    .redirectErrorStream(false).start();
            try (InputStream output = process.getInputStream()) {
                process.getOutputStream().write(request);
                process.getOutputStream().close();
                byte[] report = output.readAllBytes();
                process.waitFor();
                exchange.getResponseHeaders().add("Content-Type", "application/x-git-receive-pack-result");
                exchange.sendResponseHeaders(200, report.length);
                exchange.getResponseBody().write(report);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            } finally {
                exchange.close();
            }
        });
        server.start();
        client = new SmartHttpRefCasClient(Duration.ofSeconds(10));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void anExactHeadUpdatesTheBranch() throws Exception {
        client.update(url(), "org/repo", "token", "refs/heads/main", c2, c3);

        assertThat(head("refs/heads/main")).isEqualTo(c3);
    }

    @Test
    void aForceBackToAnAncestorOfTheCandidateIsRejected() throws Exception {
        git(bare, "update-ref", "refs/heads/main", c1);

        assertThatThrownBy(() -> client.update(url(), "org/repo", "token", "refs/heads/main", c2, c3))
                .hasMessageContaining("rejected");
        assertThat(head("refs/heads/main")).isEqualTo(c1);
    }

    @Test
    void anAdvancedHeadIsRejected() throws Exception {
        String c4 = commit("four");
        git(work, "push", bare.toString(), "HEAD:refs/heads/candidate");
        git(bare, "update-ref", "-d", "refs/heads/candidate");
        git(bare, "update-ref", "refs/heads/main", c3);

        assertThatThrownBy(() -> client.update(url(), "org/repo", "token", "refs/heads/main", c2, c4))
                .hasMessageContaining("rejected");
        assertThat(head("refs/heads/main")).isEqualTo(c3);
    }

    @Test
    void aDeleteAndACreateUseTheSameExactCheckWithoutAPack() throws Exception {
        client.update(url(), "org/repo", "token", "refs/heads/main", c2, null);
        assertThat(head("refs/heads/main")).isNull();

        client.update(url(), "org/repo", "token", "refs/heads/main", null, c3);
        assertThat(head("refs/heads/main")).isEqualTo(c3);
    }

    private String commit(String content) throws Exception {
        Files.writeString(work.resolve("file.txt"), content, StandardCharsets.UTF_8);
        git(work, "add", "file.txt");
        git(work, "commit", "-m", content);
        return git(work, "rev-parse", "HEAD").strip();
    }

    private String head(String ref) throws Exception {
        try {
            return git(bare, "rev-parse", "--verify", ref).strip();
        } catch (IllegalStateException missing) {
            return null;
        }
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String git(Path directory, String... arguments) throws Exception {
        List<String> command = new java.util.ArrayList<>();
        command.add("git");
        command.add("-C");
        command.add(directory.toString());
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", arguments) + " failed: " + output);
        }
        return output;
    }
}

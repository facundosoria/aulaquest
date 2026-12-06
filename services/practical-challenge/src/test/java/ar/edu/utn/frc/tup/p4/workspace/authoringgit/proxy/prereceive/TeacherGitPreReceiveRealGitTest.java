package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import static ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.CHALLENGE;
import static ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.PreReceiveHarness.MAIN;
import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitCommand;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitRouteValidator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitSmartRequest;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.ValidationMode;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * The real {@code git} client against the proxy: it negotiates side-band the way a teacher's machine does, produces
 * its own thin pack and prints what the proxy says. The Git provider is a JGit server in process, so this proves the
 * message the teacher reads in the terminal and that a refused push never reaches the provider. It does not go through
 * the gateway, the credential helper of the teacher or a real provider: those remain an integration gate.
 */
class TeacherGitPreReceiveRealGitTest {

    @Test
    void theTeacherSeesWhyTheRealGitPushWasRefusedAndThenPushesTheFix(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.ON)) {
            PreReceiveHarness.Commit base = harness.validTemplate(null);
            harness.seed(base, "main");
            HttpServer proxy = proxy(harness);
            try {
                Path clone = temp.resolve("teacher");
                run(temp, "git", "clone", "-q", url(proxy), clone.toString());
                run(clone, "git", "config", "user.email", "teacher@example.test");
                run(clone, "git", "config", "user.name", "Teacher");
                Files.createDirectories(clone.resolve("node_modules/dep"));
                Files.writeString(clone.resolve("node_modules/dep/index.js"), "module.exports = 1;\n");
                Files.writeString(clone.resolve("README.md"), "# Exercise v2\n");
                run(clone, "git", "add", "-A");
                run(clone, "git", "commit", "-q", "-m", "add dependencies by mistake");

                Result refused = run(clone, false, "git", "push", "origin", "main");

                assertThat(refused.exit()).isNotZero();
                assertThat(refused.output()).contains("remote: Template validation failed")
                        .contains("remote:   INV-005 main node_modules")
                        .contains("remote: Fix and push again. Nothing was uploaded to the repository.")
                        .contains("[remote rejected]");
                assertThat(harness.upstream.receivePacks.get()).as("nothing reached the provider").isZero();
                assertThat(harness.upstream.branches()).containsEntry(MAIN, base.sha());

                run(clone, "git", "rm", "-r", "-q", "--cached", "node_modules");
                run(clone, "git", "commit", "-q", "-m", "remove the dependencies");
                Result accepted = run(clone, false, "git", "push", "origin", "main");

                assertThat(accepted.exit()).as(accepted.output()).isZero();
                assertThat(harness.upstream.receivePacks.get()).isEqualTo(1);
                assertThat(harness.upstream.branches().get(MAIN)).isNotEqualTo(base.sha());
                assertThat(harness.spoolLeftovers()).isEmpty();
            } finally {
                proxy.stop(0);
            }
        }
    }

    @Test
    void inShadowTheRealGitPushGoesThroughAndPrintsTheFindings(@TempDir Path temp) throws Exception {
        try (PreReceiveHarness harness = new PreReceiveHarness(temp, ValidationMode.SHADOW)) {
            harness.seed(harness.validTemplate(null), "main");
            HttpServer proxy = proxy(harness);
            try {
                Path clone = temp.resolve("teacher");
                run(temp, "git", "clone", "-q", url(proxy), clone.toString());
                run(clone, "git", "config", "user.email", "teacher@example.test");
                run(clone, "git", "config", "user.name", "Teacher");
                Files.createDirectories(clone.resolve("node_modules/dep"));
                Files.writeString(clone.resolve("node_modules/dep/index.js"), "module.exports = 1;\n");
                run(clone, "git", "add", "-A");
                run(clone, "git", "commit", "-q", "-m", "add dependencies");

                Result pushed = run(clone, false, "git", "push", "origin", "main");

                assertThat(pushed.exit()).as(pushed.output()).isZero();
                assertThat(pushed.output()).contains("remote: Template validation (shadow, not enforced)")
                        .contains("INV-005");
                assertThat(harness.upstream.receivePacks.get()).isEqualTo(1);
            } finally {
                proxy.stop(0);
            }
        }
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private static HttpServer proxy(PreReceiveHarness harness) throws IOException {
        TeacherGitRouteValidator validator = new TeacherGitRouteValidator("/api/practical-challenge");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> handle(harness, validator, exchange));
        server.start();
        return server;
    }

    private static void handle(PreReceiveHarness harness, TeacherGitRouteValidator validator, HttpExchange exchange)
            throws IOException {
        try {
            TeacherGitSmartRequest smart = validator.validate(exchange.getRequestURI().getRawPath(),
                    exchange.getRequestURI().getRawQuery());
            byte[] body = "POST".equals(exchange.getRequestMethod()) ? exchange.getRequestBody().readAllBytes() : null;
            TeacherGitCommand command = new TeacherGitCommand(smart.challengeId(), PreReceiveHarness.REPOSITORY,
                    smart.service(), body == null ? null : new ByteArrayInputStream(body),
                    body == null ? -1 : body.length, exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("Accept"),
                    exchange.getRequestHeaders().getFirst("Git-Protocol"));
            TeacherGitResult result = harness.service.forward(command);
            if (result.contentType() != null) {
                exchange.getResponseHeaders().add("Content-Type", result.contentType());
            }
            try (InputStream response = result.body()) {
                byte[] bytes = response.readAllBytes();
                exchange.sendResponseHeaders(result.status(), bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length > 0) {
                    exchange.getResponseBody().write(bytes);
                }
            }
        } catch (RuntimeException refused) {
            byte[] bytes = String.valueOf(refused.getMessage()).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally {
            exchange.close();
        }
    }

    private static String url(HttpServer proxy) {
        return "http://127.0.0.1:" + proxy.getAddress().getPort() + "/api/practical-challenge/challenges/" + CHALLENGE
                + "/git-local/repository.git";
    }

    private static Result run(Path directory, String... command) throws Exception {
        return run(directory, true, command);
    }

    private static Result run(Path directory, boolean mustSucceed, String... command) throws Exception {
        List<String> args = new ArrayList<>(List.of(command));
        ProcessBuilder builder = new ProcessBuilder(args).directory(directory.toFile()).redirectErrorStream(true);
        builder.environment().put("GIT_TERMINAL_PROMPT", "0");
        Process process = builder.start();
        byte[] output = process.getInputStream().readAllBytes();
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        Result result = new Result(process.exitValue(), new String(output, StandardCharsets.UTF_8));
        if (mustSucceed) {
            assertThat(result.exit()).as(String.join(" ", command) + "\n" + result.output()).isZero();
        }
        return result;
    }

    private record Result(int exit, String output) {
    }
}

package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the downloaded Bash script the way {@code curl ... | bash} does (Bash reading stdin, no
 * arguments) and compares it with the full Bash command. Both must exchange the same bootstrap,
 * store the same credential through Git Credential Manager and clone the same clean URL; hostile
 * positional arguments of the caller must never reach the script because it sets its own.
 */
class TeacherGitLaunchScriptExecutionTest {

    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String EXCHANGE = "https://gateway.example.edu/api/practical-challenge"
            + "/git-local/bootstrap/exchange";
    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String CLONE = "https://gateway.example.edu/api/practical-challenge/challenges/"
            + CHALLENGE_ID + "/git-local/repository.git";
    private static final String TOKEN = "TOKEN_0123456789abcdefghijklmnop";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");

    private static final String CURL_FAKE = """
            #!/bin/sh
            printf '%s\\n' "$@" > "$PROBE_DIR/curl.args"
            previous=""
            for arg in "$@"; do
              if [ "$previous" = "--data-raw" ]; then printf '%s' "$arg" > "$PROBE_DIR/curl.body"; fi
              previous="$arg"
            done
            [ "$FAKE_MODE" != "exchange_fail" ] || exit 1
            printf '%s' "$FAKE_TOKEN"
            printf '200'
            exit 0
            """;

    private static final String GIT_FAKE = """
            #!/bin/sh
            printf '%s\\n' "$@" >> "$PROBE_DIR/git.args"
            if [ "$1" = "credential-manager" ]; then
              shift
              case "$1" in
                --version) [ "$FAKE_MODE" != "missing_gcm" ] && [ "$FAKE_MODE" != "cache_fallback" ]; exit $? ;;
                store) cat > "$PROBE_DIR/gcm.stdin"; [ "$FAKE_MODE" != "store_fail" ]; exit $? ;;
              esac
            fi
            if [ "$1" = "credential-cache" ]; then
              [ "$FAKE_MODE" != "missing_gcm" ] || exit 1
              [ "$2" != "exit" ] || exit 0
              cat > "$PROBE_DIR/cache.stdin"; exit 0
            fi
            for arg in "$@"; do
              if [ "$arg" = "clone" ]; then
                for target in "$@"; do :; done
                mkdir -p "$target/.git"
                printf '[core]\\n\\tbare = false\\n' > "$target/.git/config"
                [ "$FAKE_MODE" != "clone_fail" ]; exit $?
              fi
            done
            exit 0
            """;

    @TempDir
    Path directory;

    private static TemplateTeacherGitCloneCommandFactory factory() {
        return new TemplateTeacherGitCloneCommandFactory(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TeacherGitCloneCommandInput input() {
        return new TeacherGitCloneCommandInput(BOOTSTRAP, EXCHANGE, CLONE, REPOSITORY_SLUG, EXPIRES);
    }

    private static String downloadedBashScript() {
        return factory().buildBashScript(input());
    }

    @Test
    void downloadedBashScriptBehavesLikeTheFullBashCommand() throws Exception {
        Path full = runCommand(directory.resolve("full"), factory().buildBash(input()), Map.of(), true);
        Path downloaded = runScript(directory.resolve("downloaded"), downloadedBashScript(), Map.of(), true);

        assertThat(exit(full)).isZero();
        assertThat(exit(downloaded)).isZero();
        assertThat(Files.readString(downloaded.resolve("gcm.stdin")))
                .isEqualTo(Files.readString(full.resolve("gcm.stdin")))
                .contains("host=gateway.example.edu",
                        "path=api/practical-challenge/challenges/" + CHALLENGE_ID
                                + "/git-local/repository.git",
                        "username=teacher-git", "password=" + TOKEN);
        assertThat(Files.readString(downloaded.resolve("curl.body")))
                .isEqualTo(Files.readString(full.resolve("curl.body")))
                .contains("\"bootstrap_code\":\"" + BOOTSTRAP + "\"",
                        "\"challenge_id\":\"" + CHALLENGE_ID + "\"");
        assertThat(Files.readString(downloaded.resolve("git.args")))
                .isEqualTo(Files.readString(full.resolve("git.args")))
                .contains("clone", CLONE, REPOSITORY_SLUG)
                .doesNotContain(TOKEN, "challenge-" + CHALLENGE_ID);
        assertThat(Files.isDirectory(downloaded.resolve("work").resolve(REPOSITORY_SLUG))).isTrue();
        assertThat(Files.readString(downloaded.resolve("stdout")))
                .contains("Cloned.")
                .doesNotContain(TOKEN, BOOTSTRAP);
    }

    @Test
    void downloadedBashScriptIgnoresHostilePositionalArguments() throws Exception {
        Path attrs = run(directory.resolve("hostile"), downloadedBashScript(),
                "--hostile", "evil.example.edu", "attacker/repository.git", "forged-bootstrap",
                "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

        assertThat(exit(attrs)).isZero();
        assertThat(Files.readString(attrs.resolve("curl.body")))
                .contains("\"bootstrap_code\":\"" + BOOTSTRAP + "\"",
                        "\"challenge_id\":\"" + CHALLENGE_ID + "\"")
                .doesNotContain("evil.example.edu", "forged-bootstrap", "attacker");
        assertThat(Files.readString(attrs.resolve("gcm.stdin")))
                .contains("host=gateway.example.edu", "password=" + TOKEN)
                .doesNotContain("evil.example.edu", "forged-bootstrap");
    }

    @Test
    void downloadedBashScriptKeepsTheBootstrapAndTokenOutOfInheritedXtrace() throws Exception {
        Path attrs = runScript(directory.resolve("xtrace"), downloadedBashScript(),
                Map.of("SHELLOPTS", "xtrace"), true);

        assertThat(exit(attrs)).isZero();
        String logs = Files.readString(attrs.resolve("stdout"))
                + Files.readString(attrs.resolve("stderr"));
        assertThat(logs).doesNotContain(BOOTSTRAP, TOKEN);
        assertThat(Files.readString(attrs.resolve("gcm.stdin"))).contains("password=" + TOKEN);
    }

    @Test
    void downloadedBashScriptStoresTheTokenInTheGitCredentialCacheWhenGcmIsMissing() throws Exception {
        Path full = runCommand(directory.resolve("full"), factory().buildBash(input()),
                Map.of("FAKE_MODE", "cache_fallback"), true);
        Path downloaded = runScript(directory.resolve("downloaded"), downloadedBashScript(),
                Map.of("FAKE_MODE", "cache_fallback"), true);

        assertThat(exit(full)).isZero();
        assertThat(exit(downloaded)).isZero();
        assertThat(downloaded.resolve("gcm.stdin")).doesNotExist();
        assertThat(Files.readString(downloaded.resolve("cache.stdin")))
                .isEqualTo(Files.readString(full.resolve("cache.stdin")))
                .contains("host=gateway.example.edu", "username=teacher-git", "password=" + TOKEN);
        assertThat(Files.readString(downloaded.resolve("git.args")))
                .contains("credential-cache", "--timeout=28800", "credential.helper=cache --timeout=28800")
                .doesNotContain(TOKEN);
        assertThat(Files.readString(downloaded.resolve("stdout")))
                .contains("Cloned.")
                .doesNotContain(TOKEN, BOOTSTRAP);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "missing_git", "missing_gcm", "exchange_fail", "store_fail", "clone_fail", "target_exists"})
    void downloadedBashScriptFailsLikeTheFullCommandAndNeverLeaksTheSecrets(String scenario)
            throws Exception {
        Map<String, String> environment = Map.of("FAKE_MODE", scenario);
        boolean gitAvailable = !"missing_git".equals(scenario);
        Path full = scenarioRoot(directory.resolve("full"), scenario);
        Path downloaded = scenarioRoot(directory.resolve("downloaded"), scenario);

        Path fullRun = runCommand(full, factory().buildBash(input()), environment, gitAvailable);
        Path downloadedRun = runScript(downloaded, downloadedBashScript(), environment, gitAvailable);

        assertThat(exit(downloadedRun)).isEqualTo(exit(fullRun)).isNotZero();
        String output = logs(downloadedRun);
        assertThat(output).isEqualTo(logs(fullRun))
                .doesNotContain(TOKEN, BOOTSTRAP);
        assertThat(output).contains(expectedFailure(scenario));
        if ("missing_git".equals(scenario) || "missing_gcm".equals(scenario)
                || "exchange_fail".equals(scenario) || "target_exists".equals(scenario)) {
            assertThat(downloadedRun.resolve("gcm.stdin")).doesNotExist();
        }
        if ("missing_git".equals(scenario) || "missing_gcm".equals(scenario)
                || "target_exists".equals(scenario)) {
            assertThat(downloadedRun.resolve("curl.body")).doesNotExist();
        }
        if ("exchange_fail".equals(scenario) || "store_fail".equals(scenario)) {
            assertThat(Files.readString(downloadedRun.resolve("git.args"))).doesNotContain(CLONE);
        }
        if ("clone_fail".equals(scenario)) {
            assertThat(Files.readString(downloadedRun.resolve("git.args"))).contains(CLONE);
        }
    }

    private static Path scenarioRoot(Path base, String scenario) throws Exception {
        Path work = Files.createDirectories(base.resolve("work"));
        if ("target_exists".equals(scenario)) {
            Files.createDirectories(work.resolve(REPOSITORY_SLUG));
        }
        return base;
    }

    private static String logs(Path root) throws Exception {
        return Files.readString(root.resolve("stdout")) + Files.readString(root.resolve("stderr"));
    }

    private static int exit(Path root) throws Exception {
        return Integer.parseInt(Files.readString(root.resolve("exit")).trim());
    }

    private static String expectedFailure(String scenario) {
        return switch (scenario) {
            case "missing_git" -> "Git is required.";
            case "missing_gcm" -> "Git Credential Manager is required.";
            case "exchange_fail", "store_fail" -> "Exchange failed. Request a new command.";
            case "clone_fail" -> "Clone failed.";
            default -> "The target folder already exists.";
        };
    }

    private static Path run(Path root, String script, String... positional) throws Exception {
        return runScript(root, script, Map.of(), true, positional);
    }

    private static Path runScript(Path root, String script, Map<String, String> extraEnvironment,
            boolean gitAvailable, String... positional) throws Exception {
        Path bash = findExecutable("bash");
        Assumptions.assumeTrue(bash != null, "bash is not available");
        Path scriptFile = root.resolve("script.sh");
        Files.createDirectories(root);
        Files.writeString(scriptFile, script, StandardCharsets.UTF_8);
        ProcessBuilder builder = prepare(root, extraEnvironment, gitAvailable);
        builder.command().add(bash.toString());
        builder.command().add("-s");
        builder.command().add("--");
        builder.command().addAll(java.util.List.of(positional));
        builder.redirectInput(scriptFile.toFile());
        return execute(builder, root);
    }

    private static Path runCommand(Path root, String command, Map<String, String> extraEnvironment,
            boolean gitAvailable) throws Exception {
        Path bash = findExecutable("bash");
        Assumptions.assumeTrue(bash != null, "bash is not available");
        ProcessBuilder builder = prepare(root, extraEnvironment, gitAvailable);
        builder.command().add(bash.toString());
        builder.command().add("-c");
        builder.command().add(command);
        return execute(builder, root);
    }

    private static ProcessBuilder prepare(Path root, Map<String, String> extraEnvironment,
            boolean gitAvailable) throws Exception {
        Path bin = Files.createDirectories(root.resolve("bin"));
        executable(bin.resolve("curl"), CURL_FAKE);
        if (gitAvailable) {
            executable(bin.resolve("git"), GIT_FAKE);
        }
        Path bash = findExecutable("bash");
        Assumptions.assumeTrue(bash != null, "bash is not available");
        executable(bin.resolve("bash"), "#!/bin/sh\nexec '" + bash.toString().replace("'", "'\\''")
                + "' \"$@\"\n");
        Files.createDirectories(root.resolve("work"));
        ProcessBuilder builder = new ProcessBuilder();
        builder.redirectOutput(root.resolve("stdout").toFile());
        builder.redirectError(root.resolve("stderr").toFile());
        builder.directory(root.resolve("work").toFile());
        var environment = builder.environment();
        environment.remove("GIT_TRACE");
        environment.remove("GIT_CURL_VERBOSE");
        environment.remove("GCM_TRACE");
        environment.remove("GCM_DEBUG");
        environment.put("PATH", gitAvailable
                ? bin + File.pathSeparator + environment.getOrDefault("PATH", "")
                : bin.toString());
        environment.put("PROBE_DIR", root.toString());
        environment.put("FAKE_TOKEN", TOKEN);
        environment.put("FAKE_MODE", "success");
        environment.putAll(extraEnvironment);
        return builder;
    }

    private static Path execute(ProcessBuilder builder, Path root) throws Exception {
        Process process = builder.start();
        boolean exited = process.waitFor(30, TimeUnit.SECONDS);
        if (!exited) {
            process.destroyForcibly();
        }
        assertThat(exited).isTrue();
        Files.writeString(root.resolve("exit"), String.valueOf(process.exitValue()), StandardCharsets.UTF_8);
        return root;
    }

    private static void executable(Path path, String content) throws Exception {
        Files.writeString(path, content, StandardCharsets.UTF_8);
        assertThat(path.toFile().setExecutable(true)).isTrue();
    }

    private static Path findExecutable(String name) {
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String entry : path.split(File.pathSeparator)) {
            Path candidate = Path.of(entry.replace("\"", ""), name);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}

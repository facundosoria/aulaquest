package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Executes the generated PowerShell with disposable HTTP and credential helper doubles. */
class TeacherGitClonePowerShellRuntimeTest {

    private static final String CHALLENGE = "12345678-1234-1234-1234-123456789abc";
    private static final String BEARER = "runtime_test_device_credential_12345678901234567890";
    private static final String BASE = "https://git.example.test:8443/api/practical-challenge";
    private static final String REPOSITORY_SLUG = "runtime-challenge-professor";
    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");

    @TempDir
    Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"success", "http_failure", "wrong_challenge", "invalid_token", "store_failure", "no_gcm"})
    void executesVisibleCommandWithoutLeakingTheDeviceCredential(String scenario) throws Exception {
        Assumptions.assumeTrue(!System.getProperty("os.name").startsWith("Windows"),
                "This fixture uses disposable POSIX executables; Windows/GCM remains a separate gate");
        String powershell = System.getProperty("teacher.git.test.pwsh", executable("pwsh"));
        Assumptions.assumeTrue(powershell != null, "PowerShell is unavailable");
        Path bin = Files.createDirectory(directory.resolve("bin"));
        executable(bin.resolve("git"), """
                #!/bin/sh
                printf '%s\n' "$@" >> "$TEST_ARTIFACTS/git-args"
                env | cut -d= -f1 | sed -n '/^GIT_TRACE/p; /^GCM_TRACE/p; /^GIT_CONFIG_/p' >> "$TEST_ARTIFACTS/child-env"
                if env | grep -q runtime_test_device_credential_; then
                  printf TOKEN_LEAK >> "$TEST_ARTIFACTS/child-env"
                fi
                if [ "$1" = credential-manager ]; then
                  shift
                  exec "$TEST_ARTIFACTS/private-helper/git-credential-manager" "$@"
                fi
                for arg do
                  if [ "$arg" = clone ]; then
                    for target do :; done
                    mkdir -p "$target/.git"
                    printf '[core]\n\tbare = false\n' > "$target/.git/config"
                  fi
                done
                """);
        // Git for Windows can resolve GCM even when its executable is outside the shell PATH.
        Path helper = Files.createDirectory(directory.resolve("private-helper"));
        executable(helper.resolve("git-credential-manager"), """
                #!/bin/sh
                printf '%s\n' "$@" >> "$TEST_ARTIFACTS/gcm-args"
                env | cut -d= -f1 | sed -n '/^GIT_TRACE/p; /^GCM_TRACE/p; /^GIT_CONFIG_/p' >> "$TEST_ARTIFACTS/child-env"
                if env | grep -q runtime_test_device_credential_; then
                  printf TOKEN_LEAK >> "$TEST_ARTIFACTS/child-env"
                fi
                if [ "$1" = --version ]; then
                  [ "$TEST_SCENARIO" != no_gcm ]
                  exit $?
                fi
                cat > "$TEST_ARTIFACTS/stored"
                printf '%s\n' "$TEST_FAKE_BEARER"
                printf '%s\n' "$TEST_FAKE_BEARER" >&2
                [ "$TEST_SCENARIO" != store_failure ]
                """);
        String command = new TemplateTeacherGitCloneCommandFactory(Clock.fixed(NOW, ZoneOffset.UTC))
                .build(new TeacherGitCloneCommandInput("bootstrap_123456789012345678901234567890",
                        BASE + "/git-local/bootstrap/exchange",
                        BASE + "/challenges/" + CHALLENGE + "/git-local/repository.git",
                        REPOSITORY_SLUG, NOW.plusSeconds(300)));
        String answer = switch (scenario) {
            case "http_failure" -> "throw '" + BEARER + "'";
            case "wrong_challenge" -> "@{ bearer_token='" + BEARER
                    + "'; challenge_id='aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa' }";
            case "invalid_token" -> "@{ bearer_token='bad token'; challenge_id='" + CHALLENGE + "' }";
            default -> "@{ bearer_token='" + BEARER + "'; challenge_id='" + CHALLENGE + "' }";
        };
        Path script = directory.resolve("run.ps1");
        Files.writeString(script, """
                function Invoke-RestMethod {
                  param($Method,$Uri,$ContentType,$Body,$MaximumRedirection,$TimeoutSec)
                  [System.IO.File]::WriteAllText((Join-Path $env:TEST_ARTIFACTS 'exchanged'), 'yes')
                  if ($MaximumRedirection -ne 0 -or $TimeoutSec -ne 30) { throw 'Unsafe HTTP options' }
                """ + answer + "\n}\n" + command
                + "\nWrite-Output ('TRACE_AFTER=' + $env:GIT_TRACE)\n"
                + "Write-Output ('CONFIG_AFTER=' + $env:GIT_CONFIG_COUNT + ':' + $env:GIT_CONFIG_KEY_0)\n", StandardCharsets.UTF_8);
        Path output = directory.resolve("output");
        ProcessBuilder builder = new ProcessBuilder(powershell, "-NoProfile", "-NonInteractive", "-File", script.toString())
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().put("PATH", bin + ":" + System.getenv("PATH"));
        builder.environment().put("TEST_ARTIFACTS", directory.toString());
        builder.environment().put("TEST_SCENARIO", scenario);
        // The fake helper's output is a known test value, supplied without putting the credential in its environment.
        builder.environment().put("TEST_FAKE_BEARER", "helper-output-must-be-suppressed");
        builder.environment().put("GIT_TRACE", "inherited-trace");
        builder.environment().put("GCM_TRACE_SECRETS", "1");
        builder.environment().put("GIT_CONFIG_COUNT", "1");
        builder.environment().put("GIT_CONFIG_KEY_0", "credential.helper");
        builder.environment().put("GIT_CONFIG_VALUE_0", "untrusted-helper");
        Process process = builder.start();
        boolean exited = process.waitFor(30, TimeUnit.SECONDS);
        if (!exited) {
            process.destroyForcibly();
        }
        assertThat(exited).isTrue();
        String stdout = Files.readString(output);
        assertThat(process.exitValue()).as(stdout).isZero();
        assertThat(stdout).doesNotContain(BEARER, "helper-output-must-be-suppressed", "ParserError")
                .contains("TRACE_AFTER=inherited-trace", "CONFIG_AFTER=1:credential.helper");
        if (scenario.equals("success") || scenario.equals("store_failure")) {
            assertThat(Files.readString(directory.resolve("stored")))
                    .contains("host=git.example.test:8443", "path=api/practical-challenge/challenges/" + CHALLENGE
                            + "/git-local/repository.git", "username=teacher-git", "password=" + BEARER + "\n\n");
            assertThat(Files.readString(directory.resolve("child-env")))
                    .doesNotContain("TOKEN_LEAK", "GIT_TRACE", "GCM_TRACE", "GIT_CONFIG_");
            assertThat(Files.readString(directory.resolve("gcm-args"))).doesNotContain(BEARER);
        } else {
            assertThat(directory.resolve("stored")).doesNotExist();
        }
        if (scenario.equals("no_gcm")) {
            assertThat(stdout).contains("GCM not found.");
            assertThat(directory.resolve("exchanged")).doesNotExist();
        } else {
            assertThat(directory.resolve("exchanged")).exists();
        }
        Path target = directory.resolve(REPOSITORY_SLUG);
        if (scenario.equals("success")) {
            assertThat(Files.readString(directory.resolve("git-args"))).doesNotContain(BEARER)
                    .contains("credential.helper=", "credential.helper=manager", "credential.useHttpPath=true",
                            REPOSITORY_SLUG)
                    .doesNotContain("challenge-" + CHALLENGE);
            assertThat(Files.readString(target.resolve(".git/config")))
                    .contains("helper =", "helper = manager", "useHttpPath = true", "username = teacher-git")
                    .doesNotContain(BEARER);
        } else {
            assertThat(target).doesNotExist();
        }
    }

    private static String executable(String name) {
        for (String entry : System.getenv("PATH").split(java.io.File.pathSeparator)) {
            Path candidate = Path.of(entry, name);
            if (Files.isExecutable(candidate)) {
                return candidate.toAbsolutePath().toString();
            }
        }
        return null;
    }

    private static void executable(Path path, String script) throws Exception {
        Files.writeString(path, script, StandardCharsets.UTF_8);
        assertThat(path.toFile().setExecutable(true)).isTrue();
    }
}

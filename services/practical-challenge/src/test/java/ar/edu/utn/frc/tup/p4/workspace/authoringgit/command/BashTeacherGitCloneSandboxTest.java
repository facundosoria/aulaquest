package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the rendered command with real Bash and disposable {@code curl} and {@code git} executables.
 * No network, real Git Credential Manager or Windows runtime is used. The fakes record the request,
 * the Git Credential Manager standard input, the Git arguments and the child environment, so the
 * tests pin the exact places the reusable token may and may not appear.
 */
class BashTeacherGitCloneSandboxTest {

    private static final String BOOTSTRAP = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String EXCHANGE = "https://gateway.example.edu/api/practical-challenge"
            + "/git-local/bootstrap/exchange";
    private static final String CHALLENGE_ID = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String OTHER_CHALLENGE_ID = "11111111-2222-4333-8444-555555555555";
    private static final String CLONE = "https://gateway.example.edu/api/practical-challenge/challenges/"
            + CHALLENGE_ID + "/git-local/repository.git";
    private static final String HOST = "gateway.example.edu";
    private static final String REPOSITORY_PATH = "api/practical-challenge/challenges/" + CHALLENGE_ID
            + "/git-local/repository.git";
    private static final String TOKEN = "TOKEN_0123456789abcdefghijklmnop";
    private static final String SENTINEL = "SENTINEL_MUST_NOT_LEAK_0123456789";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant EXPIRES = Instant.parse("2099-01-01T00:00:00Z");

    private static final String EXPECTED_GCM_INPUT = "protocol=https\nhost=" + HOST + "\npath="
            + REPOSITORY_PATH + "\nusername=teacher-git\npassword=" + TOKEN + "\n\n";

    private static TeacherGitCloneCommandInput input() {
        return new TeacherGitCloneCommandInput(BOOTSTRAP, EXCHANGE, CLONE, REPOSITORY_SLUG, EXPIRES);
    }

    private static Path bash() {
        return findExecutable("bash");
    }

    private static Path findExecutable(String name) {
        String searchPath = System.getenv("PATH");
        if (searchPath == null) {
            return null;
        }
        for (String directory : searchPath.split(File.pathSeparator)) {
            try {
                Path candidate = Path.of(directory.replace("\"", ""), name);
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return candidate;
                }
            } catch (RuntimeException invalidPath) {
                // A malformed PATH entry is ignored.
            }
        }
        return null;
    }

    private static void installFakes(Path dir) throws Exception {
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path uname = bin.resolve("uname");
        Files.writeString(uname, "#!/usr/bin/env bash\nprintf '%s' \"${FAKE_OS:-Linux}\"\n", StandardCharsets.UTF_8);
        assertThat(uname.toFile().setExecutable(true)).isTrue();
        Path keychain = bin.resolve("git-credential-osxkeychain");
        Files.writeString(keychain, "#!/usr/bin/env bash\nexit 0\n", StandardCharsets.UTF_8);
        assertThat(keychain.toFile().setExecutable(true)).isTrue();
        Path curl = bin.resolve("curl");
        Files.writeString(curl, CURL_SCRIPT, StandardCharsets.UTF_8);
        assertThat(curl.toFile().setExecutable(true)).isTrue();
        Path git = bin.resolve("git");
        Files.writeString(git, GIT_SCRIPT, StandardCharsets.UTF_8);
        assertThat(git.toFile().setExecutable(true)).isTrue();
    }

    private static RunResult run(Path dir, Map<String, String> extraEnvironment) throws Exception {
        Path executable = bash();
        Assumptions.assumeTrue(executable != null, "bash is not available");
        installFakes(dir);
        Path work = Files.createDirectories(dir.resolve("work"));
        Path stdout = dir.resolve("stdout.txt");
        Path stderr = dir.resolve("stderr.txt");

        ProcessBuilder builder = new ProcessBuilder(executable.toString(), "-c",
                BashTeacherGitCloneCommandRenderer.render(input()));
        Map<String, String> environment = builder.environment();
        environment.remove("SHELLOPTS");
        environment.remove("GIT_TRACE");
        environment.remove("GIT_CURL_VERBOSE");
        environment.remove("GCM_TRACE");
        environment.remove("GCM_DEBUG");
        environment.put("PATH", dir.resolve("bin") + File.pathSeparator + environment.getOrDefault("PATH", ""));
        environment.put("PROBE_DIR", dir.toString());
        environment.put("EXPECTED_CHALLENGE", CHALLENGE_ID);
        environment.put("FAKE_TOKEN", TOKEN);
        environment.putAll(extraEnvironment);
        builder.directory(work.toFile());
        builder.redirectOutput(stdout.toFile());
        builder.redirectError(stderr.toFile());

        Process process = builder.start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("the rendered command finished").isTrue();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
        return new RunResult(process.exitValue(), Files.readString(stdout, StandardCharsets.UTF_8),
                Files.readString(stderr, StandardCharsets.UTF_8));
    }

    private static Map<String, String> traceEnvironment() {
        Map<String, String> environment = new HashMap<>();
        environment.put("GIT_TRACE", "1");
        environment.put("GIT_TRACE_UNKNOWN_SUFFIX", "1");
        environment.put("GIT_CURL_VERBOSE", "1");
        environment.put("GCM_TRACE", "1");
        environment.put("GCM_TRACE_UNKNOWN_SUFFIX", "1");
        environment.put("GCM_DEBUG", "1");
        environment.put("GIT_CONFIG_COUNT", "1");
        return environment;
    }

    private static String read(Path file) throws Exception {
        return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    }

    @Test
    void successStoresTheTokenOnlyInGcmAndClonesWithTheIsolatedHelperChain(@TempDir Path dir)
            throws Exception {
        Map<String, String> environment = traceEnvironment();
        environment.put("token", SENTINEL);
        environment.put("response", SENTINEL);
        environment.put("credential", SENTINEL);
        environment.put("password", SENTINEL);
        environment.put("bearer", SENTINEL);

        RunResult result = run(dir, environment);

        assertThat(result.exit()).isZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
        String gitLog = read(dir.resolve("git.log"));
        assertThat(gitLog).contains("[credential-manager] [--version]")
                .contains("[-c] [credential.helper=] [-c] [credential.helper=manager]")
                .contains("[credential.useHttpPath=true]")
                .contains("[credential.username=teacher-git]")
                .contains("[clone] [" + CLONE + "] [" + REPOSITORY_SLUG + "]")
                .doesNotContain("[challenge-" + CHALLENGE_ID + "]")
                .contains("config] [--local] [--add] [credential.helper] []")
                .contains("token=unset", "response=unset", "credential=unset", "password=unset",
                        "bearer=unset", "GIT_TRACE=unset", "GCM_TRACE=unset", "GIT_CURL_VERBOSE=unset",
                        "GCM_DEBUG=unset", "GIT_CONFIG_COUNT=unset",
                        "GIT_TRACE_UNKNOWN=unset", "GCM_TRACE_UNKNOWN=unset",
                        "GIT_CONFIG_NOSYSTEM=1", "GIT_CONFIG_GLOBAL=/dev/null",
                        "GIT_TERMINAL_PROMPT=0", "GCM_INTERACTIVE=never");
        String curlLog = read(dir.resolve("curl.log"));
        assertThat(curlLog).contains("[-q]", "[-f]", "[--proto]", "[=https]", "[Accept: text/plain]",
                "[Content-Type: application/json]").doesNotContain("[-L]", "[--location]");
        String body = read(dir.resolve("curl.body"));
        assertThat(body).contains("\"bootstrap_code\":\"" + BOOTSTRAP + "\"")
                .contains("\"challenge_id\":\"" + CHALLENGE_ID + "\"");
        assertThat(Files.isDirectory(dir.resolve("work").resolve(REPOSITORY_SLUG))).isTrue();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void redirectIsRejectedEvenWhenItsBodyCarriesAValidToken(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_CURL_MODE", "redirect"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertThat(read(dir.resolve("git.log"))).doesNotContain("[clone]");
        assertThat(result.stdout() + result.stderr()).contains("Exchange failed");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void aCurlFailureIsNeverFollowedByAStore(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_CURL_MODE", "curlfail"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertThat(read(dir.resolve("git.log"))).doesNotContain("[clone]");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void aMalformedTokenIsRejected(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_CURL_MODE", "malformed"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void anExtraResponseLineIsRejected(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_CURL_MODE", "extra"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void anHttpErrorStatusIsRejected(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_CURL_MODE", "http500"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void anEmptyBodyIsRejected(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_CURL_MODE", "emptybody"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void aWrongChallengeInTheServerRejectsTheExchangeBeforeAnyStore(@TempDir Path dir)
            throws Exception {
        RunResult result = run(dir, Map.of("EXPECTED_CHALLENGE", OTHER_CHALLENGE_ID));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void aGcmStoreFailureDoesNotClone(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_GCM_EXIT", "1"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
        assertThat(read(dir.resolve("git.log"))).doesNotContain("[clone]");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void macUsesKeychainWhenGcmIsMissingOrCannotStore(@TempDir Path dir) throws Exception {
        for (String mode : new String[] {"missing", "storefail"}) {
            Path runDir = Files.createDirectories(dir.resolve(mode));
            RunResult result = run(runDir, Map.of("FAKE_OS", "Darwin", "FAKE_GCM_MODE", mode));
            assertThat(result.exit()).isZero();
            assertThat(read(runDir.resolve("keychain.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
            assertThat(read(runDir.resolve("git.log")))
                    .contains("[credential.helper=osxkeychain]")
                    .contains("[credential.helper] [osxkeychain]");
            assertNoSecret(result.stdout() + result.stderr());
        }
    }

    @Test
    void linuxUsesTheGitCredentialCacheWhenGcmIsMissing(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_GCM_MODE", "missing"));

        assertThat(result.exit()).isZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertThat(read(dir.resolve("cache.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
        assertThat(read(dir.resolve("git.log")))
                .contains("[credential-cache] [--timeout=28800] [store]")
                .contains("[credential.helper=cache --timeout=28800]")
                .contains("[credential.helper] [cache --timeout=28800]");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void linuxStillRequiresAHelperBeforeExchangingWhenNeitherGcmNorCacheExist(@TempDir Path dir)
            throws Exception {
        RunResult result = run(dir, Map.of("FAKE_GCM_MODE", "missing", "FAKE_CACHE_MODE", "missing"));

        assertThat(result.exit()).isNotZero();
        assertThat(result.stderr()).contains("Git Credential Manager is required.");
        assertThat(read(dir.resolve("curl.log"))).isEmpty();
    }

    @Test
    void linuxDoesNotCloneWhenTheCacheCannotStoreTheToken(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_GCM_MODE", "missing", "FAKE_CACHE_EXIT", "1"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("git.log"))).doesNotContain("[clone]");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void macExplainsHowToInstallGcmBeforeExchangingWhenNoHelperIsAvailable(@TempDir Path dir)
            throws Exception {
        RunResult result = run(dir, Map.of("FAKE_OS", "Darwin", "FAKE_GCM_MODE", "missing",
                "FAKE_KEYCHAIN_MISSING", "1"));
        assertThat(result.exit()).isNotZero();
        assertThat(result.stderr()).contains("brew install --cask git-credential-manager");
        assertThat(read(dir.resolve("curl.log"))).isEmpty();
    }

    @Test
    void macExplainsHowToInstallGcmWhenBothStoresFail(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_OS", "Darwin", "FAKE_GCM_MODE", "storefail",
                "FAKE_KEYCHAIN_EXIT", "1"));
        assertThat(result.exit()).isNotZero();
        assertThat(result.stderr()).contains("brew install --cask git-credential-manager");
        assertThat(read(dir.resolve("git.log"))).doesNotContain("[clone]");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void aCloneFailureIsReportedWithoutLeakingTheToken(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("FAKE_GIT_MODE", "clonefail"));

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
        assertThat(read(dir.resolve("git.log"))).contains("[clone]");
        assertThat(result.stderr()).contains("Clone failed");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void aRepositoryHelperConfigurationFailureIsWarnedWithoutLeakingTheToken(@TempDir Path dir)
            throws Exception {
        RunResult result = run(dir, Map.of("FAKE_GIT_MODE", "configfail"));

        assertThat(result.exit()).isZero();
        assertThat(result.stdout()).contains("future fetches may ask for credentials");
        assertThat(read(dir.resolve("gcm.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
        assertThat(read(dir.resolve("git.log"))).contains("[clone]");
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void anExistingTargetStopsBeforeTheExchange(@TempDir Path dir) throws Exception {
        Path work = Files.createDirectories(dir.resolve("work"));
        Files.createDirectories(work.resolve(REPOSITORY_SLUG));

        RunResult result = run(dir, Map.of());

        assertThat(result.exit()).isNotZero();
        assertThat(read(dir.resolve("curl.log"))).isEmpty();
        assertThat(read(dir.resolve("gcm.stdin"))).isEmpty();
        assertNoSecret(result.stdout() + result.stderr());
    }

    @Test
    void inheritedXtraceDoesNotPrintTheToken(@TempDir Path dir) throws Exception {
        RunResult result = run(dir, Map.of("SHELLOPTS", "xtrace"));

        assertThat(result.exit()).isZero();
        assertThat(read(dir.resolve("gcm.stdin"))).isEqualTo(EXPECTED_GCM_INPUT);
        assertNoSecret(result.stdout() + result.stderr());
    }

    private static void assertNoSecret(String output) {
        assertThat(output).doesNotContain(TOKEN, SENTINEL);
    }

    private record RunResult(int exit, String stdout, String stderr) {
    }

    private static final String CURL_SCRIPT = """
            #!/usr/bin/env bash
            set +x
            set -u
            {
                printf 'ARGV'
                for arg in "$@"; do printf ' [%s]' "$arg"; done
                printf '\\nENV token=%s response=%s credential=%s password=%s bearer=%s GIT_TRACE=%s GCM_TRACE=%s GIT_CURL_VERBOSE=%s GIT_CONFIG_COUNT=%s\\n' \\
                    "${token-unset}" "${response-unset}" "${credential-unset}" "${password-unset}" \\
                    "${bearer-unset}" "${GIT_TRACE-unset}" "${GCM_TRACE-unset}" \\
                    "${GIT_CURL_VERBOSE-unset}" "${GIT_CONFIG_COUNT-unset}"
            } >> "$PROBE_DIR/curl.log"
            data=""
            url=""
            while [[ $# -gt 0 ]]; do
                case "$1" in
                    --data-raw) data=$2; shift 2 ;;
                    --write-out) shift 2 ;;
                    -H) shift 2 ;;
                    *) url=$1; shift ;;
                esac
            done
            printf '%s' "$data" > "$PROBE_DIR/curl.body"
            printf '%s' "$url" > "$PROBE_DIR/curl.url"
            case "$data" in
                *"\\"challenge_id\\":\\"$EXPECTED_CHALLENGE\\""*) ;;
                *) exit 91 ;;
            esac
            case "${FAKE_CURL_MODE:-ok}" in
                ok) printf '%s200' "$FAKE_TOKEN"; exit 0 ;;
                redirect) printf '%s302' "$FAKE_TOKEN"; exit 0 ;;
                malformed) printf 'bad token200'; exit 0 ;;
                extra) printf '%s\\n200' "$FAKE_TOKEN"; exit 0 ;;
                curlfail) printf '%s200' "$FAKE_TOKEN"; exit 22 ;;
                http500) printf '%s500' "$FAKE_TOKEN"; exit 22 ;;
                emptybody) printf '200'; exit 0 ;;
                *) exit 99 ;;
            esac
            """;

    private static final String GIT_SCRIPT = """
            #!/usr/bin/env bash
            set +x
            set -u
            {
                printf 'ARGV'
                for arg in "$@"; do printf ' [%s]' "$arg"; done
                printf '\\nENV token=%s response=%s credential=%s password=%s bearer=%s GIT_TRACE=%s GCM_TRACE=%s GIT_CURL_VERBOSE=%s GIT_CONFIG_NOSYSTEM=%s GIT_CONFIG_GLOBAL=%s GIT_TERMINAL_PROMPT=%s GCM_INTERACTIVE=%s GCM_DEBUG=%s GIT_CONFIG_COUNT=%s GIT_TRACE_UNKNOWN=%s GCM_TRACE_UNKNOWN=%s\\n' \\
                    "${token-unset}" "${response-unset}" "${credential-unset}" "${password-unset}" \\
                    "${bearer-unset}" "${GIT_TRACE-unset}" "${GCM_TRACE-unset}" \\
                    "${GIT_CURL_VERBOSE-unset}" "${GIT_CONFIG_NOSYSTEM-unset}" \\
                    "${GIT_CONFIG_GLOBAL-unset}" "${GIT_TERMINAL_PROMPT-unset}" "${GCM_INTERACTIVE-unset}" \\
                    "${GCM_DEBUG-unset}" "${GIT_CONFIG_COUNT-unset}" \\
                    "${GIT_TRACE_UNKNOWN_SUFFIX-unset}" "${GCM_TRACE_UNKNOWN_SUFFIX-unset}"
            } >> "$PROBE_DIR/git.log"
            if [[ ${1:-} == "--exec-path" && ${FAKE_KEYCHAIN_MISSING:-0} == 1 ]]; then printf '%s' "$PROBE_DIR/missing"; exit 0; fi
            if [[ ${1:-} == "--exec-path" ]]; then printf '%s' "$PROBE_DIR/bin"; exit 0; fi
            if [[ ${1:-} == "credential-cache" ]]; then
                if [[ ${FAKE_CACHE_MODE:-ok} == missing ]]; then exit 1; fi
                if [[ ${2:-} == "exit" ]]; then exit 0; fi
                cat > "$PROBE_DIR/cache.stdin"
                exit "${FAKE_CACHE_EXIT:-0}"
            fi
            if [[ ${1:-} == "credential-osxkeychain" && ${2:-} == "store" ]]; then
                cat > "$PROBE_DIR/keychain.stdin"
                exit "${FAKE_KEYCHAIN_EXIT:-0}"
            fi
            if [[ ${1:-} == "credential-manager" ]]; then
                if [[ ${2:-} == "--version" ]]; then [[ ${FAKE_GCM_MODE:-ok} != missing ]]; exit $?; fi
                if [[ ${2:-} == "store" ]]; then
                    cat > "$PROBE_DIR/gcm.stdin"
                    if [[ ${FAKE_GCM_MODE:-ok} == storefail ]]; then exit 1; fi
                    exit "${FAKE_GCM_EXIT:-0}"
                fi
                exit 1
            fi
            clone=0
            target=""
            for arg in "$@"; do
                if [[ "$arg" == "clone" ]]; then clone=1; fi
                target=$arg
            done
            if [[ $clone -eq 1 ]]; then
                if [[ ${FAKE_GIT_MODE:-ok} == "clonefail" ]]; then exit 1; fi
                mkdir -p "$target/.git"
                exit 0
            fi
            if [[ ${FAKE_GIT_MODE:-ok} == "configfail" ]]; then exit 1; fi
            exit 0
            """;
}

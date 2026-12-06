package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer.Shell;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the rendered scripts for real: a syntax check with the shell's own parser, and an execution matrix
 * against a stub {@code docker} that shadows the real one on PATH. Hermetic: everything happens in a
 * temporary directory, the real docker is never reachable (PATH holds only the stubs and, on Windows, the
 * system directory), and no container, image or volume is touched.
 *
 * <p>Each test is skipped (not failed) when its tool is missing: {@code sh} for the POSIX script, Windows
 * PowerShell or {@code pwsh} for the PowerShell one. The PowerShell matrix runs under {@code iex} with
 * {@code $ErrorActionPreference = 'Stop'} (the strictest host a student could have) and asserts that the
 * host stays alive and no terminating error leaks. The POSIX matrix can only reach the pull and run steps on
 * a machine that has a real {@code /tmp/.X11-unix} directory (the script checks the real path), so those two
 * cases are skipped elsewhere.
 */
class LaunchScriptExecutionTest {

    private static final String CODE = "7KQX-M2XP";
    private static final String IMAGE =
            "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    private static final int WINDOW = LaunchScriptRenderer.LAUNCH_WAIT_SECONDS;
    /** How long a stub app runs: well past the window, so a slow runner cannot make it look like a failure. */
    private static final int STUB_SLEEP_SECONDS = WINDOW + 25;
    /** One GiB in bytes. */
    private static final long GIB = 1L << 30;
    private static boolean x11DirectoryReady;
    private static boolean x11DirectoryCreated;
    private static final List<String> LEAK_MARKERS = List.of("CategoryInfo", "FullyQualifiedErrorId",
            "At line:", "Exception", "TerminatingError", "ParserError");

    private record Result(int exit, String out, String err, List<String> calls, List<String> reclaims) {
    }

    private record Scenario(boolean dockerPresent, Map<String, String> env) {
    }

    // ----- tool discovery -------------------------------------------------------------------------------

    private static Optional<Path> find(String... names) {
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(java.io.File.pathSeparator)) {
                for (String name : names) {
                    try {
                        Path candidate = Path.of(dir.replace("\"", ""), name);
                        if (Files.isRegularFile(candidate)) {
                            return Optional.of(candidate);
                        }
                    } catch (RuntimeException invalidPath) {
                        // A malformed PATH entry is ignored.
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** The launcher for Linux is a bash script (it shares the installer's core). */
    private static Optional<Path> sh() {
        Assumptions.assumeFalse(WINDOWS, "the bash launch script is not supported on Windows");
        return find("bash");
    }

    /**
     * Requirements any machine that runs the tests meets, so the installer's checks of RAM, processors and disk
     * never depend on the runner.
     */
    private static final DesktopRequirementsProperties LOW_REQUIREMENTS =
            new DesktopRequirementsProperties(1, 1, 1, 1, 1, 1, "20.0", 10000);

    private static String script(Shell shell, boolean open) {
        return open
                ? LaunchScriptRenderer.renderOpen(shell, IMAGE, InstallLanguage.EN, LOW_REQUIREMENTS)
                : LaunchScriptRenderer.render(shell, CODE, IMAGE, InstallLanguage.EN, LOW_REQUIREMENTS);
    }

    private static Optional<Path> powershell() {
        if (!WINDOWS) {
            return find("pwsh");
        }
        Optional<Path> found = find("powershell.exe", "pwsh", "pwsh.exe");
        if (found.isPresent()) {
            return found;
        }
        Path system = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"),
                "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        return Files.isRegularFile(system) ? Optional.of(system) : Optional.empty();
    }

    // ----- process helpers ------------------------------------------------------------------------------

    private static Result run(List<String> command, Map<String, String> env, String path, Path log)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        Map<String, String> environment = builder.environment();
        environment.keySet().removeIf(key -> key.startsWith("STUB_"));
        environment.remove("DISPLAY");
        // Windows keeps several names for the same variable (ProgramFiles, PROGRAMFILES): one of each only.
        // A null value removes the variable from the child, which is how a machine-wide folder is hidden.
        env.forEach((key, value) -> {
            environment.keySet().removeIf(existing -> existing.equalsIgnoreCase(key));
            if (value != null) {
                environment.put(key, value);
            }
        });
        environment.put("PATH", path);
        environment.put("STUB_LOG", log.toString());
        Path out = Files.createTempFile(log.getParent(), "out", ".txt");
        Path err = Files.createTempFile(log.getParent(), "err", ".txt");
        builder.redirectOutput(out.toFile()).redirectError(err.toFile());
        Process process = builder.start();
        process.getOutputStream().close();
        if (!process.waitFor(120, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("script did not finish: " + command);
        }
        List<String> calls = new ArrayList<>();
        if (Files.exists(log)) {
            for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
                if (line.startsWith("CALL ")) {
                    calls.add(line.substring("CALL ".length()).trim());
                }
            }
        }
        return new Result(process.exitValue(), Files.readString(out, StandardCharsets.UTF_8),
                Files.readString(err, StandardCharsets.UTF_8), calls, reclaims(log));
    }

    /** The cache reclaims the wsl stub logged so far, with their arguments; a watcher may still add more. */
    private static List<String> reclaims(Path log) throws IOException {
        List<String> reclaims = new ArrayList<>();
        if (Files.exists(log)) {
            for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
                if (line.startsWith("RECLAIM ")) {
                    reclaims.add(line.substring("RECLAIM ".length()).trim());
                }
            }
        }
        return reclaims;
    }

    private static Path write(Path dir, String name, String content) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        file.toFile().setExecutable(true);
        return file;
    }

    // ----- syntax -----------------------------------------------------------------------------------

    @Test
    void theBashScriptsPassTheShellSyntaxCheck(@TempDir Path dir) throws Exception {
        Optional<Path> sh = sh();
        Assumptions.assumeTrue(sh.isPresent(), "bash is not available");

        for (String script : List.of(LaunchScripts.render(Shell.POSIX, CODE, IMAGE),
                LaunchScripts.renderOpen(Shell.POSIX, IMAGE),
                LaunchScriptRenderer.render(Shell.POSIX, CODE, IMAGE, InstallLanguage.ES, LOW_REQUIREMENTS),
                LaunchScripts.invalidCode(Shell.POSIX),
                LaunchScripts.render(Shell.POSIX, CODE, null))) {
            Path file = write(dir, "script.sh", script);
            Result result = run(List.of(sh.get().toString(), "-n", file.toString()), Map.of(),
                    System.getenv("PATH"), dir.resolve("log.txt"));

            assertThat(result.exit()).as(result.err()).isZero();
            assertThat(result.err()).isBlank();
        }
    }

    @Test
    void thePowerShellScriptsPassTheRealPowerShellParser(@TempDir Path dir) throws Exception {
        Optional<Path> ps = powershell();
        Assumptions.assumeTrue(ps.isPresent(), "PowerShell is not available");
        String parse = "$errors = $null; $tokens = $null; "
                + "[void][System.Management.Automation.Language.Parser]::ParseInput("
                + "(Get-Content -Raw -LiteralPath $env:SCRIPT_PATH), [ref]$tokens, [ref]$errors); "
                + "if ($errors -and $errors.Count -gt 0) { $errors | ForEach-Object { $_.Message }; "
                + "[Environment]::Exit(3) } else { 'PARSED' }";

        for (String script : List.of(LaunchScripts.render(Shell.POWERSHELL, CODE, IMAGE),
                LaunchScripts.invalidCode(Shell.POWERSHELL),
                LaunchScripts.render(Shell.POWERSHELL, CODE, null))) {
            Path file = write(dir, "script.ps1", script);
            Result result = run(List.of(ps.get().toString(), "-NoProfile", "-NonInteractive", "-Command", parse),
                    Map.of("SCRIPT_PATH", file.toString()), System.getenv("PATH"), dir.resolve("log.txt"));

            assertThat(result.out().trim()).as(result.out() + result.err()).isEqualTo("PARSED");
            assertThat(result.exit()).isZero();
        }
    }

    // ----- PowerShell matrix ----------------------------------------------------------------------------

    private static final String DOCKER_CMD = String.join("\r\n",
            "@echo off",
            "if not \"%1\"==\"desktop\" >>\"%STUB_LOG%\" echo CALL %1",
            "if \"%1\"==\"desktop\" >>\"%STUB_LOG%\" echo CALL desktop %2",
            "if \"%1\"==\"info\" goto info",
            "if \"%1\"==\"ps\" goto ps",
            "if \"%1\"==\"pull\" goto pull",
            "if \"%1\"==\"image\" goto image",
            "if \"%1\"==\"version\" (echo 27.3.1& exit /b 0)",
            "if \"%1\"==\"run\" goto run",
            "if \"%1\"==\"desktop\" goto desktop",
            "exit /b 0",
            ":info",
            "if \"%STUB_INFO_FAIL%\"==\"1\" exit /b 1",
            "if \"%3\"==\"{{.OSType}}\" (echo linux& exit /b 0)",
            "if exist \"%STUB_DAEMON_DOWN_UNTIL%\" exit /b 1",
            "if defined STUB_SNAPSHOT if exist \"%TPI_WSLCONFIG_PATH%\" copy /y \"%TPI_WSLCONFIG_PATH%\" "
                    + "\"%STUB_SNAPSHOT%\\wslconfig.txt\" >nul",
            "if defined STUB_SNAPSHOT if exist \"%TPI_WSLCONFIG_PATH%.tpi-state\" copy /y "
                    + "\"%TPI_WSLCONFIG_PATH%.tpi-state\" \"%STUB_SNAPSHOT%\\state.txt\" >nul",
            "if exist \"%STUB_LOG%.mem\" goto memfile",
            "if \"%STUB_MEM_EMPTY%\"==\"1\" exit /b 0",
            "if defined STUB_MEM_TOTAL echo %STUB_MEM_TOTAL%",
            "if not defined STUB_MEM_TOTAL echo 5100000000",
            "exit /b 0",
            ":memfile",
            "type \"%STUB_LOG%.mem\"",
            "exit /b 0",
            ":ps",
            "if \"%STUB_NAME_USED%\"==\"1\" echo tpi-desktop",
            "exit /b 0",
            ":pull",
            "if \"%STUB_PULL_FAIL%\"==\"1\" (echo Error response from daemon: manifest unknown 1>&2& exit /b 1)",
            "exit /b 0",
            ":dockergone",
            "(goto) 2>nul & del \"%~f0\" & exit /b 0",
            ":image",
            "if \"%STUB_INFO_FAIL%\"==\"1\" exit /b 1",
            "if \"%STUB_IMAGE_MISSING%\"==\"1\" exit /b 1",
            "if defined STUB_DOCKER_GONE goto dockergone",
            "exit /b 0",
            ":run",
            "if defined STUB_MARK echo RUNNING>>\"%STUB_MARK%\"",
            "if defined STUB_RUN_ERR echo %STUB_RUN_ERR% 1>&2",
            "if defined STUB_RUN_SLEEP ping -n %STUB_RUN_SLEEP% 127.0.0.1 >nul",
            "if defined STUB_MARK echo FINISHED>>\"%STUB_MARK%\"",
            "if defined STUB_RUN_EXIT exit /b %STUB_RUN_EXIT%",
            "exit /b 0",
            ":desktop",
            "if \"%2\"==\"stop\" goto desktopstop",
            "if not defined STUB_DESKTOP_EXIT set STUB_DESKTOP_EXIT=0",
            "if not \"%STUB_DESKTOP_EXIT%\"==\"0\" exit /b %STUB_DESKTOP_EXIT%",
            "if exist \"%STUB_DAEMON_DOWN_UNTIL%\" del \"%STUB_DAEMON_DOWN_UNTIL%\"",
            "if defined STUB_MEM_AFTER_RESTART >\"%STUB_LOG%.mem\" echo %STUB_MEM_AFTER_RESTART%",
            "exit /b 0",
            ":desktopstop",
            "if defined STUB_DAEMON_DOWN_UNTIL >\"%STUB_DAEMON_DOWN_UNTIL%\" echo down",
            "if not defined STUB_DESKTOP_STOP_EXIT exit /b 0",
            "exit /b %STUB_DESKTOP_STOP_EXIT%",
            "");

    /**
     * Stub {@code wsl}: logs every call, names the distributions of {@code STUB_WSL_RUNNING} and remembers a
     * shutdown, so the wait after it sees an empty list. A cache reclaim ({@code -d docker-desktop ...}) is logged
     * as a {@code RECLAIM} line with all its arguments, apart from the calls, and fails with
     * {@code STUB_WSL_FAIL=1}. Never the real {@code wsl.exe} of the machine.
     */
    private static final String WSL_CMD = String.join("\r\n",
            "@echo off",
            "if \"%1\"==\"-d\" goto reclaim",
            ">>\"%STUB_LOG%\" echo CALL wsl %1",
            "if \"%1\"==\"--list\" goto list",
            "if \"%1\"==\"--shutdown\" goto shutdown",
            "exit /b 0",
            ":list",
            "if exist \"%STUB_LOG%.wsl-down\" exit /b 0",
            "if defined STUB_WSL_RUNNING for %%A in (%STUB_WSL_RUNNING%) do echo %%A",
            "exit /b 0",
            ":shutdown",
            ">\"%STUB_LOG%.wsl-down\" echo down",
            "exit /b 0",
            ":reclaim",
            ">>\"%STUB_LOG%\" echo RECLAIM %*",
            "if \"%STUB_WSL_FAIL%\"==\"1\" exit /b 1",
            "exit /b 0",
            "");

    private static final String WSL_SH = String.join("\n",
            "#!/bin/sh",
            "if [ \"$1\" = -d ]; then echo \"RECLAIM $*\" >> \"$STUB_LOG\"; [ \"$STUB_WSL_FAIL\" = 1 ] && exit 1; exit 0; fi",
            "echo \"CALL wsl $1\" >> \"$STUB_LOG\"",
            "case \"$1\" in",
            "  --list)",
            "    [ -e \"$STUB_LOG.wsl-down\" ] && exit 0",
            "    old=$IFS; IFS=','",
            "    for name in $STUB_WSL_RUNNING; do echo \"$name\"; done",
            "    IFS=$old",
            "    exit 0 ;;",
            "  --shutdown) : > \"$STUB_LOG.wsl-down\"; exit 0 ;;",
            "esac",
            "exit 0",
            "");

    private static final String DOCKER_SH = String.join("\n",
            "#!/bin/sh",
            "[ \"$1\" = desktop ] || echo \"CALL $1\" >> \"$STUB_LOG\"",
            "[ \"$1\" = desktop ] && echo \"CALL desktop $2\" >> \"$STUB_LOG\"",
            "echo \"ARGS $*\" >> \"$STUB_LOG\"",
            "case \"$1\" in",
            "  info)",
            "    [ \"$STUB_INFO_FAIL\" = 1 ] && exit 1",
            "    case \"$*\" in *OSType*) echo linux; exit 0 ;; *DockerRootDir*) exit 0 ;; esac",
            "    [ -e \"$STUB_DAEMON_DOWN_UNTIL\" ] && exit 1",
            "    if [ -n \"$STUB_SNAPSHOT\" ]; then cp -f \"$TPI_WSLCONFIG_PATH\""
                    + " \"$STUB_SNAPSHOT/wslconfig.txt\" 2>/dev/null; cp -f \"$TPI_WSLCONFIG_PATH.tpi-state\""
                    + " \"$STUB_SNAPSHOT/state.txt\" 2>/dev/null; fi",
            "    if [ -s \"$STUB_LOG.mem\" ]; then cat \"$STUB_LOG.mem\"; exit 0; fi",
            "    [ \"$STUB_MEM_EMPTY\" = 1 ] && exit 0",
            "    if [ -n \"$STUB_MEM_TOTAL\" ]; then echo \"$STUB_MEM_TOTAL\"; else echo 5100000000; fi",
            "    exit 0 ;;",
            "  ps) [ \"$STUB_NAME_USED\" = 1 ] && echo tpi-desktop;"
                    + " [ -n \"$STUB_NAME_TAKEN_AT_RUN\" ] && [ -e \"$STUB_NAME_TAKEN_AT_RUN\" ] && echo tpi-desktop; exit 0 ;;",
            "  version) echo 27.3.1; exit 0 ;;",
            "  image) [ \"$STUB_INFO_FAIL\" = 1 ] && exit 1; [ \"$STUB_IMAGE_MISSING\" = 1 ] && exit 1;"
                    + " if [ -n \"$STUB_DOCKER_GONE\" ]; then rm -f \"$0\"; fi; exit 0 ;;",
            "  pull) [ \"$STUB_PULL_FAIL\" = 1 ] && { echo 'Error response from daemon: manifest unknown' >&2; exit 1; };"
                    + " exit 0 ;;",
            "  run) [ -n \"$STUB_NAME_TAKEN_AT_RUN\" ] && : > \"$STUB_NAME_TAKEN_AT_RUN\";"
                    + " [ -n \"$STUB_MARK\" ] && echo RUNNING >> \"$STUB_MARK\";"
                    + " [ -n \"$STUB_RUN_ERR\" ] && echo \"$STUB_RUN_ERR\" >&2;"
                    + " [ -n \"$STUB_RUN_SLEEP\" ] && sleep \"$STUB_RUN_SLEEP\";"
                    + " [ -n \"$STUB_MARK\" ] && echo FINISHED >> \"$STUB_MARK\";"
                    + " exit \"${STUB_RUN_EXIT:-0}\" ;;",
            "  desktop)",
            "    if [ \"$2\" = stop ]; then",
            "      if [ -n \"$STUB_DAEMON_DOWN_UNTIL\" ]; then echo down > \"$STUB_DAEMON_DOWN_UNTIL\"; fi",
            "      exit \"${STUB_DESKTOP_STOP_EXIT:-0}\"",
            "    fi",
            "    [ -n \"$STUB_DESKTOP_EXIT\" ] && [ \"$STUB_DESKTOP_EXIT\" != 0 ] && exit \"$STUB_DESKTOP_EXIT\"",
            "    if [ \"$2\" = start ]; then",
            "      rm -f \"$STUB_DAEMON_DOWN_UNTIL\"",
            "      if [ -n \"$STUB_MEM_AFTER_RESTART\" ]; then echo \"$STUB_MEM_AFTER_RESTART\" > \"$STUB_LOG.mem\"; fi",
            "    fi",
            "    exit 0 ;;",
            "esac",
            "exit 0",
            "");

    /**
     * Writes the stubs of a run under the temporary directory. They shadow the real tools on the PATH, so a run
     * can never reach the real {@code wsl} (or the real docker) of this machine.
     */
    private static Path prepareStubs(Path dir, boolean dockerPresent) throws IOException {
        Path stubs = Files.createDirectories(dir.resolve("ps-stubs"));
        if (dockerPresent) {
            if (WINDOWS) {
                write(stubs, "docker.cmd", DOCKER_CMD);
            } else {
                write(stubs, "docker", DOCKER_SH);
            }
        }
        if (WINDOWS) {
            write(stubs, "wsl.cmd", WSL_CMD);
        } else {
            write(stubs, "wsl", WSL_SH);
        }
        return stubs;
    }

    /** The PATH of a run: the stubs first, then (on Windows) the system directory PowerShell itself needs. */
    private static String stubPath(Path stubs) {
        return WINDOWS
                ? stubs + ";" + System.getenv().getOrDefault("SystemRoot", "C:\\Windows") + "\\System32"
                : stubs.toString();
    }

    private Result runPowerShell(Path dir, Scenario scenario) throws Exception {
        return runPowerShell(dir, scenario, false);
    }

    private Result runPowerShell(Path dir, Scenario scenario, boolean open) throws Exception {
        Path stubs = prepareStubs(dir, scenario.dockerPresent());
        Path script = write(dir, "run.ps1", script(Shell.POWERSHELL, open));
        String command = "$ErrorActionPreference = 'Stop'; "
                + "& { iex (Get-Content -Raw -LiteralPath $env:SCRIPT_PATH) }; 'STILL ALIVE'";
        java.util.HashMap<String, String> env = new java.util.HashMap<>(scenario.env());
        env.put("SCRIPT_PATH", script.toString());
        // Never the RAM of this machine: 24 GiB, so the ceiling is 6 GiB unless the scenario says otherwise.
        env.putIfAbsent("TPI_TEST_TOTAL_RAM_BYTES", String.valueOf(24 * GIB));
        Files.createDirectories(wslConfig(dir).getParent());
        env.put("TPI_WSLCONFIG_PATH", wslConfig(dir).toString());
        env.put("TPI_DAEMON_WAIT_SECONDS", "4");
        // Never the real Docker Desktop installation of this machine. Windows gives ProgramFiles back to a
        // 64-bit child even when it is removed or overwritten, so the script searches only the folders of
        // TPI_DOCKER_SEARCH_ROOTS: the per-user folder of this run, where a test can place a fake install.
        Path searchRoot = localAppData(dir);
        env.put("LOCALAPPDATA", searchRoot.toString());
        env.put("TPI_DOCKER_SEARCH_ROOTS", searchRoot.toString());
        Path temp = Files.createDirectories(dir.resolve("tmp"));
        env.put("TEMP", temp.toString());
        env.put("TMP", temp.toString());
        env.put("TMPDIR", temp.toString());
        return run(List.of(powershell().orElseThrow().toString(), "-NoProfile", "-NonInteractive", "-Command",
                command), env, stubPath(stubs), dir.resolve("ps-log.txt"));
    }

    @Test
    void theHarnessNeverReachesTheRealWsl(@TempDir Path dir) throws Exception {
        Optional<Path> ps = powershell();
        Assumptions.assumeTrue(ps.isPresent(), "PowerShell is not available");
        Path stubs = prepareStubs(dir, true);
        Path wslStub = stubs.resolve(WINDOWS ? "wsl.cmd" : "wsl");
        String probe = "(Get-Command wsl -CommandType Application -ErrorAction SilentlyContinue"
                + " | Select-Object -First 1).Source";

        Result result = run(List.of(ps.get().toString(), "-NoProfile", "-NonInteractive", "-Command", probe),
                Map.of(), stubPath(stubs), dir.resolve("guard-log.txt"));

        assertThat(result.out().trim()).as("the stub must shadow the real wsl of this machine")
                .isEqualTo(wslStub.toString());
        assertThat(result.err()).isBlank();
    }

    private static void assertHostSurvived(Result result) {
        assertThat(result.out()).as(result.out() + "|" + result.err()).contains("STILL ALIVE");
        assertThat(result.exit()).isZero();
        for (String marker : LEAK_MARKERS) {
            assertThat(result.err()).as("terminating error leaked to stderr").doesNotContain(marker);
            assertThat(result.out()).as("terminating error leaked to stdout").doesNotContain(marker);
        }
    }

    @Test
    void powerShellRunsDockerInOrderAndLeavesTheHostAlive(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of()));

        assertHostSurvived(result);
        // The last ps is the restore: it checks that no app container runs before the file goes back.
        assertThat(result.calls()).containsExactly("info", "image", "ps", "run", "ps");
        assertThat(result.out()).contains("The IDE was closed.");
    }

    @Test
    void powerShellExplainsAMissingDockerAndRestoresTheStudentFile(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT);

        Result result = runPowerShell(dir, new Scenario(false, Map.of()));

        assertHostSurvived(result);
        assertThat(result.calls()).isEmpty();
        assertThat(result.out()).contains("APP-E03");
        assertThat(Files.readString(wslConfig(dir))).as("the student's file is back").isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellOpensDockerDesktopWhenItIsClosed(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Path down = dir.resolve("daemon-down");
        Files.writeString(down, "");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_DAEMON_DOWN_UNTIL", down.toString())));

        assertHostSurvived(result);
        assertThat(result.out()).contains("Docker Desktop is closed or still starting");
        assertThat(result.calls()).containsSubsequence("info", "desktop start", "info", "image", "ps", "run");
    }

    @Test
    void powerShellStopsWhenDockerDesktopDoesNotStart(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Path down = dir.resolve("daemon-down");
        Files.writeString(down, "");
        Map<String, String> env = Map.of("STUB_DAEMON_DOWN_UNTIL", down.toString(), "STUB_DESKTOP_EXIT", "1");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("APP-E04");
        assertThat(result.calls()).doesNotContain("pull").doesNotContain("run");
        assertThat(wslFiles(dir)).isEmpty();
    }

    @Test
    void powerShellExplainsANameInUseWithoutKillingTheHost(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_NAME_USED", "1")));

        assertHostSurvived(result);
        assertThat(result.calls()).containsExactly("info", "image", "ps");
        assertThat(result.out()).contains("docker stop tpi-desktop").contains("Your pairing code was not used.");
    }

    @Test
    void powerShellExplainsAFailedDownloadWithoutKillingTheHost(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir,
                new Scenario(true, Map.of("STUB_IMAGE_MISSING", "1", "STUB_PULL_FAIL", "1")));

        assertHostSurvived(result);
        assertThat(result.calls()).containsSubsequence("info", "image", "pull").doesNotContain("run");
        assertThat(result.out()).contains("APP-E12").contains("Your pairing code was not used.");
    }

    @Test
    void powerShellInstallsAMissingImageAndThenStartsIt(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_IMAGE_MISSING", "1")), true);

        assertHostSurvived(result);
        assertThat(result.calls()).containsSubsequence("info", "image", "pull", "ps", "run");
        assertThat(result.out()).contains("[1/7]", "Installation successful!", "[7/7] Starting the IDE",
                "The IDE was closed.").doesNotContain("pairing code");
    }

    @Test
    void powerShellAnInstalledImageIsNeitherInstalledNorDownloadedAgain(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of()), true);

        assertHostSurvived(result);
        assertThat(result.calls()).doesNotContain("pull", "version");
        assertThat(result.out()).contains("[1/2]", "[2/2] Starting the IDE").doesNotContain("[1/7]");
    }

    @Test
    void powerShellExplainsANoDisplayExitWithoutKillingTheHost(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "3")));

        assertHostSurvived(result);
        assertThat(result.calls()).containsExactly("info", "image", "ps", "run", "ps");
        assertThat(result.out()).contains("WSLg").contains("wsl --update");
    }

    @ParameterizedTest(name = "exit {0}")
    @CsvSource(delimiter = '|', value = {
        "3|    |APP-E15  The IDE cannot reach the screen",
        "4|    |APP-E16  The IDE cannot start its browser sandbox",
        "5|    |APP-E17  The IDE could not switch to its own user",
        "6|    |APP-E17  The IDE could not switch to its own user",
        "125|Conflict. The container name is already in use by container|APP-E14  The IDE is already open",
        "125|docker: invalid reference format|APP-E18  The IDE stopped before it was ready",
        "137|    |APP-E18  The IDE stopped before it was ready",
        "0|    |The IDE was closed."})
    void powerShellMapsAnEarlyExitOfTheAppAndCleansUp(int exitCode, String stderr, String expected,
            @TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = new java.util.HashMap<>();
        env.put("STUB_RUN_EXIT", String.valueOf(exitCode));
        boolean hasStderr = stderr != null && !stderr.isBlank();
        if (hasStderr) {
            env.put("STUB_RUN_ERR", stderr.trim());
        }

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains(expected);
        assertThat(result.calls()).containsExactly("info", "image", "ps", "run", "ps");
        assertThat(leftovers(dir)).as("temporary files of the launcher").isEmpty();
        if (hasStderr) {
            assertThat(result.out()).as("docker's own output is shown").contains(stderr.trim());
        }
    }

    @Test
    void powerShellLeavesTheAppRunningAfterTheWindowAndAfterTheParentExits(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Assumptions.assumeTrue(WINDOWS, "the cmd stub that sleeps is Windows-only; see the sh test for Linux");
        Path marker = dir.resolve("marker.txt");
        // ping -n N waits about N - 1 seconds.
        Map<String, String> env = Map.of("STUB_MARK", marker.toString(),
                "STUB_RUN_SLEEP", String.valueOf(STUB_SLEEP_SECONDS + 1));
        long started = System.nanoTime();
        try {
            Result result = runPowerShell(dir, new Scenario(true, env));
            long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started);

            assertHostSurvived(result);
            assertThat(seconds).as("the script waits about the window, not until the app closes")
                    .isBetween((long) WINDOW, WINDOW + 15L);
            // Fixed folder and fixed names: at most one pair stays (the child still holds it), never a GUID pair.
            assertThat(strays(dir)).as("files in the temp root").isEmpty();
            assertThat(launchDirFiles(dir)).as("files of the launch folder")
                    .allMatch(name -> name.equals("launch.out") || name.equals("launch.err")
                            || name.startsWith("wsl-restore-"));
            assertThat(launchDirFiles(dir).size()).isLessThanOrEqualTo(4);
            assertThat(result.out()).contains("The IDE is starting. You can close this window.")
                    .contains("docker stop tpi-desktop");
            assertThat(result.calls()).containsExactly("info", "image", "ps", "run");
            // The parent powershell.exe has exited by now, and the app has not finished: it was not killed with it.
            assertThat(Files.readString(marker)).contains("RUNNING").doesNotContain("FINISHED");
            assertThat(waitForMarker(marker, "FINISHED", 80))
                    .as("the hidden docker process must survive its parent and run to the end").isTrue();
        } finally {
            waitForMarker(marker, "FINISHED", 80);
            awaitWatcher(dir, 60);
        }
    }

    @Test
    void powerShellLaunchingTwiceDoesNotAccumulateFiles(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Assumptions.assumeTrue(WINDOWS, "the cmd stub that sleeps is Windows-only");
        Path marker = dir.resolve("marker.txt");
        try {
            Result first = runPowerShell(dir, new Scenario(true, Map.of("STUB_MARK", marker.toString(),
                    "STUB_RUN_SLEEP", String.valueOf(STUB_SLEEP_SECONDS + 1))));
            assertHostSurvived(first);
            assertThat(waitForMarker(marker, "FINISHED", 80)).isTrue();
            Thread.sleep(2000);

            // The second app stops at once: its early-exit path reads and deletes its own pair.
            Result second = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

            assertHostSurvived(second);
            assertThat(strays(dir)).isEmpty();
            assertThat(launchDirFiles(dir)).as("files left after two launches")
                    .allMatch(name -> name.equals("launch.out") || name.equals("launch.err")
                            || name.startsWith("wsl-restore-"));
            assertThat(launchDirFiles(dir).size()).isLessThanOrEqualTo(4);
        } finally {
            waitForMarker(marker, "FINISHED", 80);
            awaitWatcher(dir, 60);
        }
    }

    // ----- WSL settings file ----------------------------------------------------------------------------

    private static final List<String> ALL_CALLS = List.of("info", "image", "ps", "run");
    private static final String WSL_MARKER =
            "# Managed by TPI Assessment while the app runs; your own file is restored when it closes.";
    /** What the script writes into a missing file. */
    private static final String WSL_CREATED = WSL_MARKER + "\r\n[wsl2]\r\nmemory=6144MB\r\nswap=2GB\r\n\r\n"
            + "[experimental]\r\nautoMemoryReclaim=dropCache\r\n";
    /** A file of the student: a comment, other keys, another section and one value of the old standard. */
    private static final String WSL_STUDENT = "# mine\r\n[wsl2]\r\nmemory=16GB\r\nprocessors=4\r\n\r\n[boot]\r\n"
            + "systemd=true\r\n\r\n[experimental]\r\nautoMemoryReclaim=gradual\r\n";
    /** The same file under the standard: only the three keys change, and the marker comes first. */
    private static final String WSL_STUDENT_MANAGED = WSL_MARKER + "\r\n# mine\r\n[wsl2]\r\nmemory=6144MB\r\n"
            + "processors=4\r\nswap=2GB\r\n\r\n[boot]\r\nsystemd=true\r\n\r\n[experimental]\r\n"
            + "autoMemoryReclaim=dropCache\r\n";
    /** The managed file without the marker line: what the student keeps when the copy of the original is gone. */
    private static final String WSL_STUDENT_MARKERLESS = "# mine\r\n[wsl2]\r\nmemory=6144MB\r\nprocessors=4\r\n"
            + "swap=2GB\r\n\r\n[boot]\r\nsystemd=true\r\n\r\n[experimental]\r\nautoMemoryReclaim=dropCache\r\n";
    /** The text the previous version of the script wrote into a missing file. */
    private static final String WSL_LEGACY_BUILT = "[wsl2]\r\nmemory=8GB\r\nswap=4GB\r\n\r\n[experimental]\r\n"
            + "autoMemoryReclaim=gradual\r\n";

    private static void writeWslConfig(Path dir, String content) throws IOException {
        Files.createDirectories(wslConfig(dir).getParent());
        Files.writeString(wslConfig(dir), content, StandardCharsets.UTF_8);
    }

    private static void writeWslFile(Path dir, String name, String content) throws IOException {
        Files.createDirectories(wslConfig(dir).getParent());
        Files.writeString(wslConfig(dir).getParent().resolve(name), content, StandardCharsets.UTF_8);
    }

    /** A state file as the script writes it, for the cases that start from a launch that never ended. */
    private static void writeWslState(Path dir, String original, String launchId, String written)
            throws IOException {
        writeWslFile(dir, ".wslconfig.tpi-state",
                "original=" + original + "\nlaunch=" + launchId + "\nwritten=" + written + "\n");
    }

    private static String sha256(String text) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }

    private static List<String> wslFiles(Path dir) throws IOException {
        try (var files = Files.list(wslConfig(dir).getParent())) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    /** What the docker stub saw when {@code docker info} ran: a folder it copies the file and the state into. */
    private static Path snapshot(Path dir) throws IOException {
        return Files.createDirectories(dir.resolve("snapshot"));
    }

    @Test
    void powerShellWritesTheStandardBeforeLookingForDocker(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Path snapshot = snapshot(dir);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_SNAPSHOT", snapshot.toString())));

        assertHostSurvived(result);
        assertThat(Files.readString(snapshot.resolve("wslconfig.txt")))
                .as("the standard was written before docker was asked anything").isEqualTo(WSL_CREATED);
        assertThat(Files.readString(snapshot.resolve("state.txt"))).contains("original=absent")
                .contains("launch=").contains("written=");
        // The app stopped at once, so nothing of ours is left behind and no file of the student came back.
        assertThat(wslFiles(dir)).isEmpty();
        assertThat(result.out()).contains("The IDE was closed.");
    }

    @Test
    void powerShellOverwritesTheStudentValuesAndKeepsEveryOtherLine(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT);
        Path snapshot = snapshot(dir);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_SNAPSHOT", snapshot.toString())));

        assertHostSurvived(result);
        assertThat(Files.readString(snapshot.resolve("wslconfig.txt"))).isEqualTo(WSL_STUDENT_MANAGED);
        assertThat(Files.readString(snapshot.resolve("state.txt"))).contains("original=present");
        // The app stopped at once: the student's own file is back, byte for byte, with no copy left behind.
        assertThat(Files.readString(wslConfig(dir))).isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellRestoresTheOriginalWhenTheAppDoesNotStart(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
        assertThat(result.out()).contains("APP-E18");
    }

    @Test
    void powerShellKeepsAManagedFileWhoseOriginalCopyIsGone(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        // An orphan managed file (no state, no copy): it must never be deleted, only lose the marker line.
        writeWslConfig(dir, WSL_STUDENT_MANAGED);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).as("the settings of the student survive, without the marker")
                .isEqualTo(WSL_STUDENT_MARKERLESS);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellRestoresAManagedFileFromItsSurvivingCopy(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        // The orphan file and the copy of the original: the copy is what the student had.
        writeWslConfig(dir, WSL_STUDENT_MANAGED);
        writeWslFile(dir, ".wslconfig.tpi-original", WSL_STUDENT);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellKeepsTheFileWhenTheStateWasWrittenButTheWriteNeverLanded(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        // A crash between the state and the replace: the state exists and the file is still the student's.
        writeWslConfig(dir, WSL_STUDENT);
        writeWslFile(dir, ".wslconfig.tpi-original", WSL_STUDENT);
        writeWslState(dir, "present", "00000000000000000000000000000000", sha256(WSL_STUDENT_MANAGED));

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(result.calls()).as("the launch is not wasted, the app still runs").contains("run");
        assertThat(Files.readString(wslConfig(dir))).isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).as("nothing is demoted to .old").containsExactly(".wslconfig");
    }

    @Test
    void powerShellNeverDeletesTheFileOfACorruptState(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT_MANAGED);
        writeWslFile(dir, ".wslconfig.tpi-original", WSL_STUDENT);
        // No original= line at all: a corrupt state must not be read as "the student had no file".
        writeWslFile(dir, ".wslconfig.tpi-state",
                "launch=00000000000000000000000000000000\nwritten=" + sha256(WSL_STUDENT_MANAGED) + "\n");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).as("the surviving copy of the original is used")
                .isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellMigratesTheOldTpiBackup(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_LEGACY_BUILT);
        writeWslFile(dir, ".wslconfig.tpi-backup", WSL_STUDENT);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).as("the backup of the old script was the original")
                .isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellTreatsTheOldCreatedFileAsNoOriginal(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_LEGACY_BUILT);

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(wslFiles(dir)).as("that file came from the script, so it is not the file of the student")
                .isEmpty();
    }

    @Test
    void powerShellKeepsTheStudentEditMadeDuringTheSession(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        String edited = WSL_STUDENT_MANAGED + "# my own edit\r\n";
        writeWslConfig(dir, edited);
        writeWslFile(dir, ".wslconfig.tpi-original", WSL_STUDENT);
        writeWslState(dir, "present", "00000000000000000000000000000000", sha256(WSL_STUDENT_MANAGED));

        Result result = runPowerShell(dir, new Scenario(true, Map.of()));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).as("the edit of the student stays").isEqualTo(edited);
        assertThat(Files.readString(wslFile(dir, ".wslconfig.tpi-original.old"))).isEqualTo(WSL_STUDENT);
        assertThat(Files.exists(wslFile(dir, ".wslconfig.tpi-state"))).isFalse();
    }

    @Test
    void powerShellSkipsTheWslSettingsWhenAsked(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("TPI_SKIP_WSLCONFIG", "1")));

        assertHostSurvived(result);
        assertThat(Files.exists(wslConfig(dir))).isFalse();
        assertThat(wslFiles(dir)).isEmpty();
        assertThat(result.calls()).containsExactlyElementsOf(ALL_CALLS);
    }

    // ----- WSL memory verification and consented restart ------------------------------------------------

    /** A MemTotal inside the band of the 6 GiB ceiling of a 24 GiB computer: [6 GiB x 0.93, 6 GiB]. */
    private static final String APPLIED_MEM_TOTAL = "6200000000";
    /** About 11.6 GiB: the default 50 % of a 23.8 GB host, as observed on the developer's machine. */
    private static final String NOT_APPLIED_MEM_TOTAL = "12455000000";
    /** 3.5 GiB: below the ceiling but at least 2 GiB, as the student's own settings may leave it. */
    private static final String USABLE_MEM_TOTAL = "3758096384";
    /** 1.5 GiB: the app cannot start. */
    private static final String TOO_SMALL_MEM_TOTAL = "1610612736";
    /** What the script says when a restart does not happen and the launch goes on. */
    private static final String CONTINUING = "The IDE starts anyway with the memory WSL has now.";

    @ParameterizedTest(name = "{0} bytes of RAM give memory={1}MB")
    @CsvSource({
        "25769803776, 6144",
        "8589934592, 6144",
        "8482560000, 6041",
        "6442450944, 4096",
        "4294967296, 2048",
        "3221225472, 2048"})
    void powerShellWritesTheCeilingOfThisComputer(long ramBytes, long ceilingMb, @TempDir Path dir)
            throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Path snapshot = snapshot(dir);
        // A MemTotal inside the band of that ceiling, so no restart is offered.
        String memTotal = String.valueOf(ceilingMb * 1024 * 1024 - 10 * 1024 * 1024);
        Map<String, String> env = Map.of("TPI_TEST_TOTAL_RAM_BYTES", String.valueOf(ramBytes),
                "STUB_SNAPSHOT", snapshot.toString(), "STUB_MEM_TOTAL", memTotal);

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(Files.readString(snapshot.resolve("wslconfig.txt")))
                .isEqualTo(WSL_CREATED.replace("memory=6144MB", "memory=" + ceilingMb + "MB"));
        assertThat(result.calls()).as("the VM has the ceiling: no restart").containsExactly("info", "image", "ps",
                "run", "ps");
    }

    @Test
    void powerShellLaunchesWithoutAskingWhenTheStandardIsApplied(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_MEM_TOTAL", APPLIED_MEM_TOTAL)));

        assertHostSurvived(result);
        assertThat(result.calls()).containsSubsequence("info", "image", "ps", "run");
        assertThat(result.calls()).noneMatch(call -> call.startsWith("wsl") || call.startsWith("desktop"));
        assertThat(result.out()).doesNotContain(CONTINUING);
    }

    @Test
    void powerShellLaunchesWithoutAskingWhenTheVmIsBelowTheCeilingButUsable(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_MEM_TOTAL", USABLE_MEM_TOTAL,
                "TPI_RESTART_ANSWER", "y")));

        assertHostSurvived(result);
        assertThat(result.calls()).as("a smaller VM of the student is usable: no restart")
                .containsExactly("info", "image", "ps", "run", "ps");
        assertThat(result.out()).doesNotContain("WSL is using").doesNotContain(CONTINUING);
    }

    @Test
    void powerShellLaunchesAFourGibComputerWhoseVmHasItsCeiling(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        // Ceiling 2 GiB; Docker reports a little less than that, which is still the ceiling, not a too small VM.
        Map<String, String> env = Map.of("TPI_TEST_TOTAL_RAM_BYTES", String.valueOf(4 * GIB),
                "STUB_MEM_TOTAL", "2050000000");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.calls()).containsExactly("info", "image", "ps", "run", "ps");
    }

    @Test
    void powerShellLaunchesAnywayWhenTheStudentDeclines(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL)));

        assertHostSurvived(result);
        assertThat(result.out()).contains("WSL is using 11.6 GiB of memory. For the course it is limited to 6144 MB")
                .contains("WSL and Docker Desktop were not restarted").contains(CONTINUING)
                .doesNotContain("was not launched").doesNotContain("Your pairing code was not used.");
        assertThat(result.calls()).as("no restart, and the app starts")
                .containsExactly("info", "image", "ps", "wsl --list", "run", "ps");
        assertThat(wslFiles(dir)).as("the app stopped at once: the student's file is back").isEmpty();
    }

    @Test
    void powerShellRestartsWslWhenTheStudentAgrees(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL,
                "STUB_MEM_AFTER_RESTART", APPLIED_MEM_TOTAL, "TPI_RESTART_ANSWER", "y",
                "STUB_WSL_RUNNING", "Ubuntu");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        // The app check runs once, before the restart: after it no container is left.
        assertThat(result.calls()).containsSubsequence("info", "image", "ps", "wsl --list", "desktop stop",
                "wsl --shutdown", "wsl --list", "desktop start", "info", "info", "run");
        assertThat(result.out()).contains("Restarting WSL and Docker Desktop").doesNotContain(CONTINUING);
    }

    @Test
    void powerShellNamesTheDistributionsThatWillClose(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL,
                "STUB_WSL_RUNNING", "Ubuntu,docker-desktop", "TPI_RESTART_ANSWER", "n");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("what is running in WSL and Docker closes: Ubuntu, docker-desktop.");
        assertThat(result.calls()).containsExactly("info", "image", "ps", "wsl --list", "run", "ps");
    }

    @Test
    void powerShellLaunchesAnywayWhenWslStillDoesNotTakeTheLimit(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL, "TPI_RESTART_ANSWER", "y",
                "STUB_WSL_RUNNING", "Ubuntu");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("WSL did not take the course memory limit").contains(CONTINUING);
        assertThat(result.calls()).containsSubsequence("desktop stop", "wsl --shutdown", "desktop start", "info",
                "run");
    }

    @Test
    void powerShellLaunchesAnywayWhenDockerDesktopCannotBeStoppedForTheRestart(@TempDir Path dir)
            throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL, "TPI_RESTART_ANSWER", "y",
                "STUB_DESKTOP_STOP_EXIT", "1");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("has no \"docker desktop\" command").contains(CONTINUING);
        assertThat(result.calls()).as("no shutdown without a stopped Docker Desktop, and the app starts")
                .containsExactly("info", "image", "ps", "wsl --list", "desktop stop", "run", "ps");
    }

    @Test
    void powerShellStopsWhenTheVmIsTooSmallForTheApp(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = Map.of("STUB_MEM_TOTAL", TOO_SMALL_MEM_TOTAL, "TPI_RESTART_ANSWER", "n");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("Docker has 1.5 GiB and the IDE needs at least 2 GiB.")
                .contains("APP-E19")
                .contains("Your pairing code was not used.").doesNotContain(CONTINUING);
        assertThat(result.calls()).as("the restart is offered, then the launch stops before the code is used")
                .containsExactly("info", "image", "ps", "wsl --list", "ps");
        assertThat(wslFiles(dir)).as("the student's file is back").isEmpty();
    }

    @Test
    void powerShellStopsWhenTheDaemonDoesNotComeBack(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Path down = dir.resolve("daemon-down");
        Map<String, String> env = Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL, "TPI_RESTART_ANSWER", "y",
                "STUB_DAEMON_DOWN_UNTIL", down.toString(), "STUB_DESKTOP_EXIT", "1",
                "STUB_WSL_RUNNING", "Ubuntu");
        long started = System.nanoTime();

        Result result = runPowerShell(dir, new Scenario(true, env));
        long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started);

        assertHostSurvived(result);
        assertThat(result.out()).contains("APP-E04");
        assertThat(seconds).as("the daemon wait is TPI_DAEMON_WAIT_SECONDS").isLessThan(60L);
        assertThat(result.calls()).doesNotContain("run");
    }

    @Test
    void powerShellOffersTheRestartForAnUnreadableMemoryAndLaunchesAnyway(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_MEM_EMPTY", "1")));

        assertHostSurvived(result);
        assertThat(result.out()).contains("Could not read how much memory WSL has.").contains(CONTINUING);
        assertThat(result.calls()).containsExactly("info", "image", "ps", "wsl --list", "run", "ps");
    }

    // ----- VM cache given back to Windows ---------------------------------------------------------------

    @Test
    void powerShellGivesTheVmCacheBackOnceAfterTheInstall(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_IMAGE_MISSING", "1")));

        assertHostSurvived(result);
        assertThat(result.reclaims()).as("one reclaim, in the Docker VM, after the pull").hasSize(1);
        assertThat(result.reclaims().get(0)).startsWith("-d docker-desktop --exec sh -c ")
                .contains("sync; echo 1 > /proc/sys/vm/drop_caches", "echo 1 > /proc/sys/vm/compact_memory")
                .doesNotContain("-gt", "grep ^Cached");
    }

    @Test
    void powerShellDoesNotReclaimBeforeStartingAnInstalledImage(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir, new Scenario(true, Map.of()), true);

        assertHostSurvived(result);
        assertThat(result.calls()).containsExactly("info", "image", "ps", "run", "ps");
        assertThat(result.reclaims()).as("nothing was downloaded, so nothing filled the cache").isEmpty();
    }

    @Test
    void powerShellDoesNotReclaimWhenThePullFails(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir,
                new Scenario(true, Map.of("STUB_IMAGE_MISSING", "1", "STUB_PULL_FAIL", "1")));

        assertHostSurvived(result);
        assertThat(result.reclaims()).isEmpty();
    }

    @Test
    void powerShellIgnoresAFailingWslReclaim(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");

        Result result = runPowerShell(dir,
                new Scenario(true, Map.of("STUB_WSL_FAIL", "1", "STUB_IMAGE_MISSING", "1")));

        assertHostSurvived(result);
        assertThat(result.reclaims()).hasSize(1);
        assertThat(result.calls()).containsSubsequence("image", "pull", "run");
        assertThat(result.out()).contains("The IDE was closed.");
    }

    @Test
    void powerShellRestoresTheFileWhenTheAppCannotBeStarted(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT);

        // The docker client disappears after the image check (an antivirus, a cleanup tool): the run cannot start.
        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_DOCKER_GONE", "1")));

        assertHostSurvived(result);
        assertThat(result.out()).contains("APP-E18");
        assertThat(result.calls()).doesNotContain("run");
        assertThat(Files.readString(wslConfig(dir))).as("the student's own file is back")
                .isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    // ----- WSL settings restored when the app closes ----------------------------------------------------

    /** Waits until the watcher of the app put the file back and deleted its own files. */
    private static boolean awaitWatcher(Path dir, int seconds) throws Exception {
        for (int i = 0; i < seconds * 2; i++) {
            if (!Files.exists(wslFile(dir, ".wslconfig.tpi-state")) && watcherFiles(dir).isEmpty()) {
                return true;
            }
            Thread.sleep(500);
        }
        return false;
    }

    /** The files of a watcher: their names carry the launch id, so two launches never share them. */
    private static List<String> watcherFiles(Path dir) throws IOException {
        return launchDirFiles(dir).stream().filter(name -> name.startsWith("wsl-restore-")).sorted().toList();
    }

    @Test
    void powerShellRestoresTheStudentFileWhenTheAppCloses(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Assumptions.assumeTrue(WINDOWS, "the cmd stub that sleeps is Windows-only");
        Path marker = dir.resolve("marker.txt");
        writeWslConfig(dir, WSL_STUDENT);
        Map<String, String> env = Map.of("STUB_MARK", marker.toString(),
                "STUB_RUN_SLEEP", String.valueOf(WINDOW + 11));
        try {
            Result result = runPowerShell(dir, new Scenario(true, env));

            assertHostSurvived(result);
            assertThat(Files.readString(wslConfig(dir))).as("the app runs with the standard")
                    .isEqualTo(WSL_STUDENT_MANAGED);
            assertThat(watcherFiles(dir)).as("the watcher of this launch").hasSize(2)
                    .anyMatch(name -> name.endsWith(".ps1")).anyMatch(name -> name.endsWith(".started"));
            assertThat(waitForMarker(marker, "FINISHED", 80)).isTrue();
            assertThat(awaitWatcher(dir, 60)).as("the watcher restores the file when the app ends").isTrue();
            assertThat(Files.readString(wslConfig(dir))).isEqualTo(WSL_STUDENT);
            assertThat(wslFiles(dir)).containsExactly(".wslconfig");
            assertThat(watcherFiles(dir)).isEmpty();
        } finally {
            waitForMarker(marker, "FINISHED", 80);
            awaitWatcher(dir, 60);
        }
    }

    @Test
    void powerShellWatcherGivesTheCacheBackWhileTheAppRunsAndStillRestoresTheFile(@TempDir Path dir)
            throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Assumptions.assumeTrue(WINDOWS, "the cmd stub that sleeps is Windows-only");
        Path marker = dir.resolve("marker.txt");
        writeWslConfig(dir, WSL_STUDENT);
        // Every reclaim fails: the watcher must ignore it, keep its loop and still put the file back.
        Map<String, String> env = Map.of("STUB_MARK", marker.toString(),
                "STUB_RUN_SLEEP", String.valueOf(WINDOW + 11), "TPI_RECLAIM_SECONDS", "2", "STUB_WSL_FAIL", "1");
        try {
            Result result = runPowerShell(dir, new Scenario(true, env));

            assertHostSurvived(result);
            assertThat(result.reclaims()).as("the launcher reclaims once, after the pull").hasSize(1);
            assertThat(waitForMarker(marker, "FINISHED", 80)).isTrue();
            assertThat(awaitWatcher(dir, 60)).as("the watcher restores the file when the app ends").isTrue();
            List<String> reclaims = reclaims(dir.resolve("ps-log.txt"));
            assertThat(reclaims.size()).as("the watcher reclaims while the app is open").isGreaterThanOrEqualTo(3);
            assertThat(reclaims).allMatch(call -> call.startsWith("-d docker-desktop --exec sh -c ")
                    && call.contains("sync") && call.contains("drop_caches") && call.contains("compact_memory"));
            // Every call, after the pull and from the watcher, drops the cache with no threshold.
            assertThat(reclaims).noneMatch(call -> call.contains("-gt") || call.contains("grep ^Cached"));
            assertThat(Files.readString(wslConfig(dir))).isEqualTo(WSL_STUDENT);
            assertThat(wslFiles(dir)).containsExactly(".wslconfig");
            assertThat(watcherFiles(dir)).isEmpty();
        } finally {
            waitForMarker(marker, "FINISHED", 80);
            awaitWatcher(dir, 60);
        }
    }

    @Test
    void powerShellRecoversAWatcherThatNeverRan(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT_MANAGED);
        writeWslFile(dir, ".wslconfig.tpi-original", WSL_STUDENT);
        writeWslState(dir, "present", "00000000000000000000000000000000", sha256(WSL_STUDENT_MANAGED));

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_RUN_EXIT", "137")));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).as("the recovery put the seeded original back")
                .isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellASecondLaunchDoesNotRestoreUnderARunningApp(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT_MANAGED);
        writeWslFile(dir, ".wslconfig.tpi-original", WSL_STUDENT);
        writeWslState(dir, "present", "00000000000000000000000000000000", sha256(WSL_STUDENT_MANAGED));

        Result result = runPowerShell(dir, new Scenario(true, Map.of("STUB_NAME_USED", "1")));

        assertHostSurvived(result);
        assertThat(result.out()).contains("The IDE is already open");
        assertThat(Files.readString(wslConfig(dir))).as("the running app keeps the managed file")
                .isEqualTo(WSL_STUDENT_MANAGED);
        assertThat(wslFiles(dir))
                .containsExactly(".wslconfig", ".wslconfig.tpi-original", ".wslconfig.tpi-state");
    }

    // ----- Docker Desktop found outside the PATH, and the skip that still verifies ----------------------

    /** The per-user folder Docker Desktop uses; the machine-wide one cannot be redirected in a child process. */
    private static Path localAppData(Path dir) throws IOException {
        return Files.createDirectories(dir.resolve("local-app-data"));
    }

    /** A real executable of this machine, used where a test needs something Windows can start. */
    private static Path systemExe(String name) {
        return Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32", name);
    }

    /** Copies a real executable to the place the script looks at, byte for byte. */
    private static void placeExe(Path target, String systemName) throws IOException {
        Path source = systemExe(systemName);
        Assumptions.assumeTrue(Files.isRegularFile(source), systemName + " is not available");
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
    }

    @Test
    void powerShellFindsADockerClientInTheKnownFolder(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Assumptions.assumeTrue(WINDOWS, "the fallback folder is a Windows path");
        writeWslConfig(dir, WSL_STUDENT);
        // Not on the PATH: only the folder Docker Desktop uses. The client answers nothing useful, so the
        // daemon never comes up; what matters is that the client was found there, not reported missing.
        placeExe(localAppData(dir).resolve("Programs").resolve("DockerDesktop").resolve("resources")
                .resolve("bin").resolve("docker.exe"), "where.exe");

        Result result = runPowerShell(dir, new Scenario(false, Map.of()));

        assertHostSurvived(result);
        assertThat(result.out()).contains("Docker Desktop is closed or still starting")
                .doesNotContain("APP-E03");
        assertThat(Files.readString(wslConfig(dir))).as("the student's file is back").isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellOpensDockerDesktopFromItsExecutableWhenThePluginFails(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Assumptions.assumeTrue(WINDOWS, "the fallback starts a real Windows executable");
        Path down = dir.resolve("daemon-down");
        Files.writeString(down, "");
        // A real executable stands in for Docker Desktop: starting it must succeed even when the plugin fails.
        // where.exe exits at once, so nothing keeps the temporary folder locked afterwards.
        placeExe(localAppData(dir).resolve("Programs").resolve("DockerDesktop").resolve("Docker Desktop.exe"),
                "where.exe");
        Map<String, String> env = Map.of("STUB_DAEMON_DOWN_UNTIL", down.toString(), "STUB_DESKTOP_EXIT", "1");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.calls()).contains("desktop start");
        // The daemon wait only happens when the executable was started: it asks docker info more than once.
        assertThat(result.calls().stream().filter("info"::equals).count())
                .as("Start-Process of Docker Desktop.exe ran").isGreaterThanOrEqualTo(3L);
        assertThat(result.out()).contains("APP-E04");
        assertThat(wslFiles(dir)).isEmpty();
    }

    @Test
    void powerShellDoesNotOfferAUselessRestartWhenTheFileDoesNotSetTheStandard(@TempDir Path dir)
            throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        Map<String, String> env = Map.of("TPI_SKIP_WSLCONFIG", "1", "STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL,
                "TPI_RESTART_ANSWER", "y");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(Files.exists(wslConfig(dir))).as("the file is not written").isFalse();
        assertThat(result.out()).contains("WSL is using 11.6 GiB")
                .contains("do not set the course memory limit, so restarting WSL would not help")
                .contains(CONTINUING).doesNotContain("Your pairing code was not used.");
        assertThat(result.calls()).as("no restart: it would close the student's work for nothing; the app starts")
                .containsExactly("info", "image", "ps", "run");
    }

    @Test
    void powerShellSkipsTheFileButStillAsksForTheRestartWhenTheFileSetsTheStandard(@TempDir Path dir)
            throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT_MARKERLESS);
        Map<String, String> env = Map.of("TPI_SKIP_WSLCONFIG", "1", "STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL);

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(Files.readString(wslConfig(dir))).as("the file is not touched").isEqualTo(WSL_STUDENT_MARKERLESS);
        assertThat(result.out()).contains("WSL is using 11.6 GiB").contains(CONTINUING);
        // No answer in a non-interactive host counts as no: the restart is skipped and the app starts.
        assertThat(result.calls()).containsExactly("info", "image", "ps", "wsl --list", "run");
    }

    @Test
    void powerShellDeclinesTheRestartForAnAnswerThatIsNotAYes(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        // "skip" and "stop" start with the letters of a yes, but only a real yes may close WSL and Docker.
        for (String answer : List.of("skip", "stop", "yep", "no")) {
            Path run = Files.createDirectories(dir.resolve(answer));
            Result result = runPowerShell(run, new Scenario(true, Map.of("STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL,
                    "TPI_RESTART_ANSWER", answer)));

            assertHostSurvived(result);
            assertThat(result.out()).as(answer).contains("WSL and Docker Desktop were not restarted");
            assertThat(result.calls()).as(answer).doesNotContain("desktop stop");
        }
    }

    @Test
    void powerShellReportsAnOpenIdeBeforeInstallingAndPutsTheFileBack(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT);
        // The image of the course is new (not installed) and an older IDE container exists: the install never
        // starts, and the settings this launch wrote go back although that container is there.
        Map<String, String> env = Map.of("STUB_NAME_USED", "1", "STUB_IMAGE_MISSING", "1");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("APP-E14  The IDE is already open", "Your pairing code was not used.");
        assertThat(result.calls()).containsExactly("info", "image", "ps");
        assertThat(Files.readString(wslConfig(dir))).as("the student's file is back").isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void powerShellNeverOffersTheRestartWhileTheAppIsOpen(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        writeWslConfig(dir, WSL_STUDENT);
        // An app of an older version is open on the old VM: a restart would close it in the middle of an exam.
        Map<String, String> env = Map.of("STUB_NAME_USED", "1", "STUB_MEM_TOTAL", NOT_APPLIED_MEM_TOTAL,
                "TPI_RESTART_ANSWER", "y");

        Result result = runPowerShell(dir, new Scenario(true, env));

        assertHostSurvived(result);
        assertThat(result.out()).contains("already open");
        assertThat(result.calls()).containsExactly("info", "image", "ps");
        assertThat(Files.readString(wslConfig(dir)))
                .as("this launch wrote the file and no watcher of it will run: the student's file is back")
                .isEqualTo(WSL_STUDENT);
        assertThat(wslFiles(dir)).containsExactly(".wslconfig");
    }

    @Test
    void theHarnessNeverReachesTheRealDockerInstallation(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(powershell().isPresent(), "PowerShell is not available");
        // No stub and nothing in the search folder of the run: a real installation of this machine (machine-wide
        // or per user) must stay invisible, so the script reports Docker as missing and calls nothing.
        Result result = runPowerShell(dir, new Scenario(false, Map.of()));

        assertHostSurvived(result);
        assertThat(result.out()).contains("APP-E03")
                .doesNotContain("Docker Desktop is closed or still starting");
        assertThat(result.calls()).isEmpty();
    }

    // ----- POSIX matrix ---------------------------------------------------------------------------------

    private Result runPosix(Path dir, String kernel, boolean dockerPresent, Map<String, String> env)
            throws Exception {
        return runPosix(dir, kernel, dockerPresent, env, false);
    }

    private Result runPosix(Path dir, String kernel, boolean dockerPresent, Map<String, String> env, boolean open)
            throws Exception {
        return runPosix(dir, kernel, dockerPresent, env, open, SCRIPT_TOOLS);
    }

    private Result runPosix(Path dir, String kernel, boolean dockerPresent, Map<String, String> env, boolean open,
            List<String> tools) throws Exception {
        Path stubs = Files.createDirectories(dir.resolve("sh-stubs"));
        write(stubs, "uname", "#!/bin/sh\nif [ \"$1\" = -m ]; then echo x86_64; else echo " + kernel + "; fi\n");
        if (dockerPresent) {
            write(stubs, "docker", DOCKER_SH);
        }
        Path script = write(dir, "run.sh", script(Shell.POSIX, open));
        Path temp = Files.createDirectories(dir.resolve("tmp"));
        java.util.HashMap<String, String> withTemp = new java.util.HashMap<>(env);
        withTemp.put("TMPDIR", temp.toString());
        // The stubs shadow docker and uname. The other tools the script and its installer call are linked from
        // wherever this machine keeps them, so the real docker is still never reachable.
        String path = stubs + java.io.File.pathSeparator + linkScriptTools(dir, tools);
        return run(List.of(sh().orElseThrow().toString(), script.toString()), withTemp, path,
                dir.resolve("sh-log.txt"));
    }

    /** Tools the launcher and its installer call besides the stubbed docker and uname; setsid is optional. */
    private static final List<String> SCRIPT_TOOLS = List.of("mktemp", "rm", "nohup", "sleep", "tail", "grep",
            "setsid", "sed", "awk", "nproc", "getconf", "df", "tr", "cat");

    /** Links the tools the launcher needs into one folder, wherever the machine keeps them. */
    private static Path linkScriptTools(Path dir, List<String> names) throws IOException {
        Path tools = Files.createDirectories(dir.resolve("tools"));
        for (String tool : names) {
            Optional<Path> real = find(tool);
            if (real.isPresent()) {
                Files.createSymbolicLink(tools.resolve(tool), real.get());
            }
        }
        return tools;
    }

    /** Launcher files straight in the temp root (anything but the dedicated launch folder). */
    private static List<String> strays(Path dir) throws IOException {
        try (var files = Files.list(dir.resolve("tmp"))) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.startsWith("tpi-desktop") && !name.equals("tpi-desktop-launch")).toList();
        }
    }

    /** The WSL settings file the script is pointed at: never the real one of this machine. */
    private static Path wslConfig(Path dir) {
        return dir.resolve("wsl-home").resolve(".wslconfig");
    }

    /** Any of the files the script keeps next to the WSL settings file. */
    private static Path wslFile(Path dir, String name) {
        return wslConfig(dir).getParent().resolve(name);
    }

    /** Files inside the dedicated launch folder of the PowerShell launcher. */
    private static List<String> launchDirFiles(Path dir) throws IOException {
        Path launchDir = dir.resolve("tmp").resolve("tpi-desktop-launch");
        if (!Files.isDirectory(launchDir)) {
            return List.of();
        }
        try (var files = Files.list(launchDir)) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }

    private static List<String> leftovers(Path dir) throws IOException {
        List<String> all = new ArrayList<>(strays(dir));
        all.addAll(launchDirFiles(dir));
        return all;
    }

    /** Waits until the marker file holds the text; false when it never does. */
    private static boolean waitForMarker(Path marker, String text, int seconds) throws Exception {
        for (int i = 0; i < seconds * 2; i++) {
            if (Files.exists(marker) && Files.readString(marker).contains(text)) {
                return true;
            }
            Thread.sleep(500);
        }
        return false;
    }

    private static boolean x11DirectoryExists(Path scratch) throws Exception {
        Result probe = run(List.of(sh().orElseThrow().toString(), "-c", "[ -d /tmp/.X11-unix ]"), Map.of(),
                System.getenv("PATH"), scratch.resolve("probe-log.txt"));
        return probe.exit() == 0;
    }

    /**
     * The POSIX script checks the real {@code /tmp/.X11-unix}. When it is missing and this process may create
     * it, it is created here (an empty directory, as an X server would leave it) and removed afterwards, only
     * if this test created it. Otherwise the cases that need it are skipped, honestly.
     */
    @BeforeAll
    static void prepareX11Directory() throws Exception {
        // On Windows sh() aborts by assumption; here that would abort the whole class, PowerShell tests included.
        if (WINDOWS || sh().isEmpty()) {
            return;
        }
        Path scratch = Files.createTempDirectory("x11-probe");
        try {
            if (!x11DirectoryExists(scratch)) {
                run(List.of(sh().get().toString(), "-c", "mkdir /tmp/.X11-unix"), Map.of(), System.getenv("PATH"),
                        scratch.resolve("mk-log.txt"));
                x11DirectoryCreated = x11DirectoryExists(scratch);
            }
            x11DirectoryReady = x11DirectoryExists(scratch);
        } finally {
            Files.deleteIfExists(scratch.resolve("probe-log.txt"));
            Files.deleteIfExists(scratch.resolve("mk-log.txt"));
            try (var leftovers = Files.list(scratch)) {
                leftovers.forEach(file -> file.toFile().delete());
            }
            Files.deleteIfExists(scratch);
        }
    }

    @AfterAll
    static void removeX11DirectoryWeCreated() throws Exception {
        if (x11DirectoryCreated) {
            Path scratch = Files.createTempDirectory("x11-cleanup");
            try {
                run(List.of(sh().orElseThrow().toString(), "-c", "rmdir /tmp/.X11-unix"), Map.of(),
                        System.getenv("PATH"), scratch.resolve("rm-log.txt"));
            } finally {
                try (var leftovers = Files.list(scratch)) {
                    leftovers.forEach(file -> file.toFile().delete());
                }
                Files.deleteIfExists(scratch);
            }
        }
    }

    private static boolean hasX11Directory(Path dir) {
        return x11DirectoryReady;
    }

    @Test
    void shRunsTheInstallerOnAnotherSystemAndStopsWithItsError(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");

        Result result = runPosix(dir, "Darwin", true, Map.of("DISPLAY", ":1"));

        assertThat(result.exit()).isEqualTo(1);
        assertThat(result.out()).contains("[1/6] Supported operating system", "APP-E01", "macOS tab",
                "Your pairing code was not used.");
        assertThat(result.calls()).doesNotContain("image", "pull", "run");
    }

    @Test
    void shRunsTheInstallerWithoutDockerAndExplainsIt(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");

        Result result = runPosix(dir, "Linux", false, Map.of("DISPLAY", ":1"));

        assertThat(result.exit()).isEqualTo(1);
        assertThat(result.out()).contains("APP-E03  Docker is not installed")
                .doesNotContain("The IDE is not installed on this computer yet");
        assertThat(result.calls()).isEmpty();
    }

    @Test
    void shRunsTheInstallerWithAStoppedDaemonAndExplainsIt(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");

        Result result = runPosix(dir, "Linux", true, Map.of("DISPLAY", ":1", "STUB_INFO_FAIL", "1"));

        assertThat(result.exit()).isEqualTo(1);
        assertThat(result.out()).contains("APP-E04  Docker is not running");
        // Before giving up it asks the other sockets that exist on this machine (Docker Desktop, the system
        // engine, rootless), so the number of extra "info" calls depends on the host.
        assertThat(result.calls()).startsWith("image", "info", "info").containsOnly("image", "info");
    }

    @Test
    void shExplainsANameInUse(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");

        Result result = runPosix(dir, "Linux", true, Map.of("DISPLAY", ":1", "STUB_NAME_USED", "1"));

        assertThat(result.exit()).isEqualTo(1);
        assertThat(result.out()).contains("APP-E14  The IDE is already open", "docker stop tpi-desktop",
                "Your pairing code was not used.");
        assertThat(result.calls()).containsExactly("image", "ps");
    }

    @Test
    void shExplainsAMissingDisplayOfAnInstalledIde(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");

        Result result = runPosix(dir, "Linux", true, Map.of());

        assertThat(result.exit()).isEqualTo(1);
        assertThat(result.out()).contains("[1/2] Graphical session available", "APP-E11");
        assertThat(result.calls()).containsExactly("image");
    }

    @Test
    void shExplainsAFailedDownload(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");

        Result result = runPosix(dir, "Linux", true,
                Map.of("DISPLAY", ":1", "STUB_IMAGE_MISSING", "1", "STUB_PULL_FAIL", "1"));

        assertThat(result.exit()).isEqualTo(1);
        assertThat(result.out()).contains("APP-E12", "docker: Error response from daemon: manifest unknown",
                "Your pairing code was not used.");
        assertThat(result.calls()).containsSubsequence("image", "info", "pull").doesNotContain("run");
    }

    @Test
    void shInstallsAMissingImageAndThenStartsIt(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");

        Result result = runPosix(dir, "Linux", true, Map.of("DISPLAY", ":1", "STUB_IMAGE_MISSING", "1"), true);

        assertThat(result.exit()).isZero();
        assertThat(result.out()).contains("AulaQuest - Practical IDE launcher",
                "The IDE is not installed on this computer yet", "[1/6] Supported operating system",
                "[5/6]", "[OK] Installation successful!", "[6/6] Starting the IDE", "[OK] The IDE was closed.")
                .doesNotContain("pairing code");
        assertThat(result.calls()).containsSubsequence("image", "info", "version", "pull", "ps", "run");
    }

    @Test
    void shAnInstalledImageIsNeitherInstalledNorDownloadedAgain(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");

        Result result = runPosix(dir, "Linux", true, Map.of("DISPLAY", ":1"), true);

        assertThat(result.exit()).isZero();
        assertThat(result.out()).contains("[1/2] Graphical session available", "[2/2] Starting the IDE")
                .doesNotContain("[1/6]", "not installed");
        assertThat(result.calls()).containsExactly("image", "ps", "run");
    }

    @Test
    void shWarnsThatTheCodeCanExpireDuringTheDownloadOnlyWithACode(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");
        Map<String, String> env = Map.of("DISPLAY", ":1", "STUB_IMAGE_MISSING", "1");

        Result pairing = runPosix(Files.createDirectories(dir.resolve("pairing")), "Linux", true, env, false);
        Result open = runPosix(Files.createDirectories(dir.resolve("open")), "Linux", true, env, true);

        assertThat(pairing.out()).contains("The pairing code expires 5 minutes after it was requested");
        assertThat(open.out()).doesNotContain("pairing code");
    }

    @Test
    void shWithoutMktempStillRecognisesANameTakenAtTheStart(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");
        List<String> withoutMktemp = SCRIPT_TOOLS.stream().filter(tool -> !"mktemp".equals(tool)).toList();
        Map<String, String> env = Map.of("DISPLAY", ":1", "STUB_RUN_EXIT", "125",
                "STUB_NAME_TAKEN_AT_RUN", dir.resolve("taken").toString());

        Result result = runPosix(dir, "Linux", true, env, false, withoutMktemp);

        assertThat(result.exit()).isEqualTo(125);
        assertThat(result.out()).contains("APP-E14  The IDE is already open", "Your pairing code was not used.")
                .doesNotContain("APP-E18");
        assertThat(result.calls()).containsExactly("image", "ps", "run", "ps");
    }

    @Test
    void shWithoutMktempReportsAnyOther125AsAnEarlyStop(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");
        List<String> withoutMktemp = SCRIPT_TOOLS.stream().filter(tool -> !"mktemp".equals(tool)).toList();

        Result result = runPosix(dir, "Linux", true, Map.of("DISPLAY", ":1", "STUB_RUN_EXIT", "125"), false,
                withoutMktemp);

        assertThat(result.exit()).isEqualTo(125);
        assertThat(result.out()).contains("APP-E18");
    }

    @Test
    void shTranslatesANoDisplayExitAndPropagatesTheCode(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");

        Result result = runPosix(dir, "Linux", true, Map.of("DISPLAY", ":1", "STUB_RUN_EXIT", "3"));

        assertThat(result.exit()).isEqualTo(3);
        assertThat(result.out()).contains("APP-E15", "xhost +SI:localuser:", "x11-xserver-utils",
                "xorg-xhost");
        assertThat(result.calls()).containsExactly("image", "ps", "run");
    }

    @ParameterizedTest(name = "exit {0}")
    @CsvSource(delimiter = '|', value = {
        "4|    |APP-E16  The IDE cannot start its browser sandbox",
        "5|    |APP-E17  The IDE could not switch to its own user",
        "125|Conflict. The container name is already in use by container|APP-E14  The IDE is already open",
        "125|docker: invalid reference format|APP-E18  The IDE stopped before it was ready",
        "137|    |APP-E18  The IDE stopped before it was ready"})
    void shMapsAnEarlyExitOfTheAppPropagatesItAndCleansUp(int exitCode, String stderr, String expected,
            @TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");
        Map<String, String> env = new java.util.HashMap<>(Map.of("DISPLAY", ":1",
                "STUB_RUN_EXIT", String.valueOf(exitCode)));
        boolean hasStderr = stderr != null && !stderr.isBlank();
        if (hasStderr) {
            env.put("STUB_RUN_ERR", stderr.trim());
        }

        Result result = runPosix(dir, "Linux", true, env);

        assertThat(result.exit()).isEqualTo(exitCode);
        assertThat(result.out()).contains(expected);
        if (hasStderr) {
            assertThat(result.out()).as("docker's own output is shown").contains("docker: " + stderr.trim());
        }
        assertThat(result.calls()).containsExactly("image", "ps", "run");
        assertThat(leftovers(dir)).as("temporary files of the launcher").isEmpty();
    }

    @Test
    void shLeavesTheAppRunningAfterTheWindowAndAfterTheShellExits(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(sh().isPresent(), "bash is not available");
        Assumptions.assumeTrue(hasX11Directory(dir), "/tmp/.X11-unix is not present on this machine");
        Path marker = dir.resolve("marker.txt");
        Map<String, String> env = Map.of("DISPLAY", ":1", "STUB_MARK", marker.toString(),
                "STUB_RUN_SLEEP", String.valueOf(STUB_SLEEP_SECONDS));
        long started = System.nanoTime();
        try {
            Result result = runPosix(dir, "Linux", true, env);
            long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started);

            assertThat(result.exit()).isZero();
            assertThat(seconds).isBetween((long) WINDOW, WINDOW + 15L);
            assertThat(result.out()).contains("[OK] The IDE is starting. You can close this window.")
                    .contains("docker stop tpi-desktop");
            assertThat(Files.readString(marker)).contains("RUNNING").doesNotContain("FINISHED");
            assertThat(leftovers(dir)).isEmpty();
            assertThat(waitForMarker(marker, "FINISHED", 80))
                    .as("the background docker must survive the script that started it").isTrue();
        } finally {
            waitForMarker(marker, "FINISHED", 80);
        }
    }
}

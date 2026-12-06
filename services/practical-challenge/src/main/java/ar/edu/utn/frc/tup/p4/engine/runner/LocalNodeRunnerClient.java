package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Opt-in developer-machine Node runner. This is not a security sandbox. */
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.local-node-runner", name = "enabled", havingValue = "true")
public final class LocalNodeRunnerClient implements RunnerClient {
    /** Maximum configurable execution budget. */
    private static final long MAX_TIMEOUT_SECONDS = 3600;

    /** Process boundary. */
    private final NodeProcessExecutor executor;
    /** Workspace boundary. */
    private final Supplier<LocalNodeWorkspace> workspaces;
    /** Parent environment to sanitize. */
    private final Map<String, String> parentEnvironment;
    /** Shared budget for installation and tests. */
    private final Duration timeout;
    /** Report mapper. */
    private final VitestJunitReportMapper mapper = new VitestJunitReportMapper();

    /**
     * Creates the real developer runner.
     * @param seconds total run budget
     */
    @Autowired
    public LocalNodeRunnerClient(@Value("${app.engine.local-node-runner.timeout-seconds:180}") long seconds) {
        this(new SystemNodeProcessExecutor(), DiskNodeWorkspace::new, System.getenv(), seconds);
    }

    /**
     * Creates a runner with injectable process and filesystem boundaries.
     * @param processes process implementation
     * @param factory fresh workspace supplier
     * @param environment parent environment to sanitize
     * @param seconds total run budget
     */
    LocalNodeRunnerClient(NodeProcessExecutor processes, Supplier<LocalNodeWorkspace> factory,
            Map<String, String> environment, long seconds) {
        if (seconds < 1 || seconds > MAX_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException("Local Node timeout must be between 1 and 3600 seconds");
        }
        executor = processes;
        workspaces = factory;
        parentEnvironment = Map.copyOf(environment);
        timeout = Duration.ofSeconds(seconds);
    }

    @Override
    public RunnerResult run(List<SourceFile> files, List<FileContent> testFiles, String sandboxImageId) {
        try (LocalNodeWorkspace workspace = workspaces.get()) {
            files.forEach(file -> writeInput(workspace, file.getPath(), file.getContent()));
            testFiles.forEach(file -> workspace.write(file.getPath(), file.getContent()));
            workspace.write(".runner-user.npmrc", "");
            workspace.write(".runner-global.npmrc", "");
            Map<String, String> environment = environment(workspace);
            long started = System.nanoTime();
            if (execute(List.of("node", "--version"), workspace, environment, started).exitCode() != 0) {
                throw new IllegalStateException("Local Node runtime unavailable");
            }
            String install = workspace.exists("package-lock.json") ? "ci" : "install";
            NodeProcessExecutor.Outcome dependencies = execute(List.of("npm", install, "--no-audit", "--no-fund"),
                    workspace, environment, started);
            if (dependencies.exitCode() != 0) {
                return RunnerResult.of("Local Node dependency installation failed", List.of());
            }
            NodeProcessExecutor.Outcome run = execute(List.of("npx", "--no-install", "vitest", "run",
                    "--reporter=junit", "--outputFile=" + DiskNodeWorkspace.REPORT_FILENAME), workspace, environment, started);
            if (!workspace.exists(DiskNodeWorkspace.REPORT_FILENAME)) {
                return RunnerResult.of("Vitest could not load or execute the test suite", List.of());
            }
            RunnerResult result = mapper.parse(workspace.report(), testFiles);
            if (run.exitCode() > 1 || run.exitCode() != 0 && result.passedCount() == result.totalCount()
                    && !result.hasCompilationError()) {
                return RunnerResult.of("Vitest could not load or execute the test suite", List.of());
            }
            return result;
        }
    }

    private void writeInput(LocalNodeWorkspace workspace, String path, String content) {
        if (Path.of(path).normalize().toString().startsWith(".runner-")) {
            throw new IllegalArgumentException("Reserved local Node runner path");
        }
        workspace.write(path, content);
    }

    private NodeProcessExecutor.Outcome execute(List<String> command, LocalNodeWorkspace workspace,
            Map<String, String> environment, long started) {
        Duration remaining = timeout.minusNanos(System.nanoTime() - started);
        return executor.execute(command, workspace.root(), environment, remaining);
    }

    private Map<String, String> environment(LocalNodeWorkspace workspace) {
        Map<String, String> clean = new HashMap<>();
        for (String allowed : List.of("PATH", "HOME", "USERPROFILE", "TEMP", "TMP", "SystemRoot")) {
            parentEnvironment.entrySet().stream().filter(entry -> allowed.equalsIgnoreCase(entry.getKey()))
                    .findFirst().ifPresent(entry -> clean.put(allowed, entry.getValue()));
        }
        clean.put("CI", "true");
        clean.put("NPM_CONFIG_USERCONFIG", workspace.root().resolve(".runner-user.npmrc").toString());
        clean.put("NPM_CONFIG_GLOBALCONFIG", workspace.root().resolve(".runner-global.npmrc").toString());
        clean.put("NPM_CONFIG_CACHE", workspace.root().resolve(".runner-npm-cache").toString());
        return Map.copyOf(clean);
    }
}

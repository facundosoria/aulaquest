package ar.edu.utn.frc.tup.p4.engine.runner;

import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Runs Node tools without a shell, draining output while retaining at most 64 KiB. */
@Slf4j
public final class SystemNodeProcessExecutor implements NodeProcessExecutor {
    /** Node command basename. */
    private static final String NODE_COMMAND = "node";

    /** Maximum retained output bytes per command. */
    static final int MAX_OUTPUT_BYTES = 65_536;

    /** Output reader join budget in milliseconds. */
    private static final long READER_JOIN_MILLIS = 1000;
    /** Output drain buffer length. */
    private static final int READ_BUFFER_BYTES = 4096;

    /** Process startup boundary. */
    private final ProcessStarter starter;
    /** Whether the platform uses Windows batch shims. */
    private final boolean windows;

    /** Creates the system process boundary. */
    public SystemNodeProcessExecutor() {
        this(ProcessBuilder::start, System.getProperty("os.name").startsWith("Windows"));
    }

    /**
     * Supplies process startup for deterministic timeout and output tests.
     * @param processStarter process creation
     * @param windowsPlatform whether to resolve Windows npm JavaScript entry points
     */
    SystemNodeProcessExecutor(ProcessStarter processStarter, boolean windowsPlatform) {
        starter = processStarter;
        windows = windowsPlatform;
    }

    @Override
    public Outcome execute(List<String> command, Path directory, Map<String, String> environment, Duration timeout) {
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalStateException("Local Node runner timed out");
        }
        try {
            ProcessBuilder builder = new ProcessBuilder(nativeCommand(command, environment)).directory(directory.toFile())
                    .redirectErrorStream(true);
            builder.environment().clear();
            builder.environment().putAll(environment);
            Process process = starter.start(builder);
            try (InputStream input = process.getInputStream()) {
                ByteArrayOutputStream captured = new ByteArrayOutputStream();
                Thread reader = Thread.ofVirtual().start(() -> drain(input, captured));
                try {
                    if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                        throw new IllegalStateException("Local Node runner timed out");
                    }
                    reader.join(READER_JOIN_MILLIS);
                    return new Outcome(process.exitValue(), captured.toString(StandardCharsets.UTF_8));
                } finally {
                    killTree(process);
                    process.waitFor(2, TimeUnit.SECONDS);
                    reader.join(READER_JOIN_MILLIS);
                }
            }
        } catch (IOException unavailable) {
            throw new UncheckedIOException("Local Node runner unavailable: Node/npm could not be started", unavailable);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Local Node runner interrupted", interrupted);
        }
    }

    private void drain(InputStream input, ByteArrayOutputStream captured) {
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        try (input) {
            int count = input.read(buffer);
            while (count != -1) {
                int remaining = MAX_OUTPUT_BYTES - captured.size();
                if (remaining > 0) {
                    captured.write(buffer, 0, Math.min(count, remaining));
                }
                count = input.read(buffer);
            }
        } catch (IOException closed) {
            log.debug("Local Node output pipe closed ({})", closed.getClass().getSimpleName());
        }
    }

    private void killTree(Process process) {
        List<ProcessHandle> children = process.descendants().toList();
        children.reversed().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        children.forEach(handle -> handle.onExit().completeOnTimeout(handle, 2, TimeUnit.SECONDS).join());
    }

    private List<String> nativeCommand(List<String> command, Map<String, String> environment) throws IOException {
        // Avoid Windows shell expansion by invoking npm's JavaScript entry point.
        if (!windows) {
            return command;
        }
        Path node = executable("node.exe", environment);
        if (NODE_COMMAND.equals(command.getFirst())) {
            List<String> result = new ArrayList<>(command);
            result.set(0, node.toString());
            return result;
        }
        Path shim = executable(command.getFirst() + ".cmd", environment);
        Path cli = shim.getParent().resolve("node_modules/npm/bin/" + command.getFirst() + "-cli.js");
        if (!Files.isRegularFile(cli)) {
            throw new IOException("Cannot locate the npm CLI beside its Windows shim");
        }
        List<String> result = new ArrayList<>(List.of(node.toString(), cli.toString()));
        result.addAll(command.subList(1, command.size()));
        return result;
    }

    private Path executable(String name, Map<String, String> environment) throws IOException {
        for (String directory : environment.getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            Path candidate = Path.of(directory).resolve(name);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IOException("Required local tool missing from PATH: " + name);
    }
    /** Checked process startup boundary. */
    @FunctionalInterface
    interface ProcessStarter {
        /**
         * Starts a configured process.
         * @param builder command, working directory and sanitized environment
         * @return started process
         * @throws IOException if startup fails
         */
        Process start(ProcessBuilder builder) throws IOException;
    }
}


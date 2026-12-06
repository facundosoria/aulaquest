package ar.edu.utn.frc.tup.p4.engine.runner;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Temporary workspace with portable path checks and bounded reads. */
final class DiskNodeWorkspace implements LocalNodeWorkspace {
    /** Report basename. */
    static final String REPORT_FILENAME = ".runner-report.xml";
    /** Fresh project root. */
    private final Path projectRoot;

    /** Creates a temporary project directory. */
    DiskNodeWorkspace() {
        try {
            projectRoot = Files.createTempDirectory("engine-local-node-");
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot create local Node workspace", failure);
        }
    }

    @Override
    public Path root() {
        return projectRoot;
    }

    @Override
    public void write(String path, String content) {
        Path target = resolve(path);
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, content);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot write local Node workspace", failure);
        }
    }

    @Override
    public boolean exists(String path) {
        return Files.isRegularFile(resolve(path));
    }

    @Override
    public byte[] report() {
        try (InputStream input = Files.newInputStream(projectRoot.resolve(REPORT_FILENAME))) {
            byte[] xml = input.readNBytes(VitestJunitReportMapper.MAX_BYTES + 1);
            if (xml.length > VitestJunitReportMapper.MAX_BYTES) {
                throw new IllegalArgumentException("Vitest report exceeds the size limit");
            }
            return xml;
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read local Vitest report", failure);
        }
    }

    private Path resolve(String path) {
        if (path == null || path.isBlank() || path.contains("\\") || path.contains(":") || path.startsWith("/")) {
            throw new IllegalArgumentException("Unsafe local Node workspace path");
        }
        Path target = projectRoot.resolve(path).normalize();
        if (!target.startsWith(projectRoot) || target.equals(projectRoot)) {
            throw new IllegalArgumentException("Unsafe local Node workspace path");
        }
        return target;
    }

    @Override
    public void close() {
        LocalRunnerSupport.deleteRecursively(projectRoot);
    }
}

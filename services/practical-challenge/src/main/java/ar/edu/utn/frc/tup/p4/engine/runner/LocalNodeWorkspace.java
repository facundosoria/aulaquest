package ar.edu.utn.frc.tup.p4.engine.runner;

import java.nio.file.Path;

/** Filesystem boundary; unit tests supply an in-memory fake. */
public interface LocalNodeWorkspace extends AutoCloseable {
    /** @return the project directory */
    Path root();
    /**
     * Writes a safe relative path.
     * @param path relative destination
     * @param content UTF-8 text
     */
    void write(String path, String content);
    /**
     * Tests for a regular file.
     * @param path relative path
     * @return whether it exists
     */
    boolean exists(String path);
    /** @return bounded report bytes */
    byte[] report();
    /** Deletes all workspace content. */
    @Override
    void close();
}

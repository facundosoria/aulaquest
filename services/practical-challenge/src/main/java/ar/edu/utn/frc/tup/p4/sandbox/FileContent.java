package ar.edu.utn.frc.tup.p4.sandbox;

import lombok.Builder;
import lombok.Value;

/**
 * A single source file, identified by its path within the execution
 * workspace and its content. Shared vocabulary type between the code
 * storage, instructor tests and sandbox execution ports, since this
 * package is where solution and test files converge into one request.
 */
@Value
@Builder
public class FileContent {

    /**
     * Path of the file within the execution workspace.
     */
    private final String path;

    /**
     * Content of the file.
     */
    private final String content;
}

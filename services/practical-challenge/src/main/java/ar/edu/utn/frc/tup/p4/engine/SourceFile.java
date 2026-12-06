package ar.edu.utn.frc.tup.p4.engine;

import lombok.Builder;
import lombok.Value;

/**
 * One file of the solution submitted by the student. The engine core
 * receives the solution as a list of these, so a single-file solution is
 * just a list of one, and multi-file solutions are additive.
 */
@Value
@Builder
public class SourceFile {

    /**
     * Path of the file relative to the solution root, including
     * subfolders that mirror its package when applicable (e.g.
     * {@code ar/edu/utn/Main.java}).
     */
    private final String path;

    /**
     * Full text content of the file.
     */
    private final String content;
}

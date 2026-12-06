package ar.edu.utn.frc.tup.p4.engine.feedback;

/**
 * Where a {@link FeedbackItem} comes from. Each source has its own
 * granularity: the static analysis, the compiler and the runtime can
 * point at a line of the student's code, while a test case can only be
 * named, never explained.
 */
public enum FeedbackSource {

    /**
     * Finding of the static analysis, with line and method.
     */
    STATIC,

    /**
     * Diagnostic of the compiler, with file, line and column.
     */
    COMPILE,

    /**
     * Exception or timeout of the student's code while running, with
     * the line of the student's own file.
     */
    RUNTIME,

    /**
     * Behaviour of a test case, identified only by its display name.
     */
    CASE
}

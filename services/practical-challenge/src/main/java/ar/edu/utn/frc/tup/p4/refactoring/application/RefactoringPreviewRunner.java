package ar.edu.utn.frc.tup.p4.refactoring.application;

/** Runs hidden tests and metrics against a professor's unsaved editor draft. */
public interface RefactoringPreviewRunner {

    /** Distinguishes preview messages from attempt and baseline messages. */
    String CORRELATION_PREFIX = "refactoring-preview:";

    /**
     * Starts one preview, locally or in the sandbox.
     * @param run immutable preview inputs
     * @return completed evidence or the accepted sandbox execution identifier
     */
    RefactoringPreviewHandoff start(RefactoringPreviewRun run);
}

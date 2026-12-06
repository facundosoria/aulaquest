package ar.edu.utn.frc.tup.p4.bugfix.application;

/** Runs hidden tests against a professor's unsaved editor draft. */
public interface BugFixPreviewRunner {

    /** Distinguishes preview messages from attempt and baseline messages. */
    String CORRELATION_PREFIX = "bug-fix-preview:";

    /**
     * Starts one preview, locally or in the sandbox.
     * @param run immutable preview inputs
     * @return completed evidence or the accepted sandbox execution identifier
     */
    BugFixPreviewHandoff start(BugFixPreviewRun run);
}

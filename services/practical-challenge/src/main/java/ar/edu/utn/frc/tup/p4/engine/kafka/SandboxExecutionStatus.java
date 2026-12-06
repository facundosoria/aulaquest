package ar.edu.utn.frc.tup.p4.engine.kafka;

/**
 * Terminal status of a sandbox execution, as the {@code EXECUTION_COMPLETED}
 * event reports it. {@code QUEUED} and {@code RUNNING} are not terminal, so
 * the sandbox never publishes the event for them.
 */
public enum SandboxExecutionStatus {

    /**
     * The run finished; its result has to be fetched. It may still say that
     * the solution did not compile.
     */
    COMPLETED,

    /**
     * The run was aborted for exceeding its time budget.
     */
    TIMEOUT,

    /**
     * The run was aborted for exceeding its memory budget.
     */
    MEMORY_LIMIT,

    /**
     * The sandbox itself failed. It says nothing about the student's code, so
     * it must not be graded.
     */
    INTERNAL_ERROR
}

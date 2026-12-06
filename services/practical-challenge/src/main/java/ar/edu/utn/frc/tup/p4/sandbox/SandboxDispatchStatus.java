package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * Status carried by the sandbox's {@code 202 Accepted} dispatch response.
 * The statuses of the later, asynchronous result ({@code COMPLETED},
 * {@code TIMEOUT}, {@code MEMORY_LIMIT}, {@code INTERNAL_ERROR}) belong to
 * a different call this package does not make.
 */
public enum SandboxDispatchStatus {

    /**
     * The execution was accepted and is waiting its turn.
     */
    QUEUED
}

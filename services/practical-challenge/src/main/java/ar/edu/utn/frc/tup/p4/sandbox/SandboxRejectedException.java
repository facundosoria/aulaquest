package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * Thrown by a {@link SandboxExecutionClient} when the sandbox rejects the
 * bundle itself (4xx): the same payload gets the same answer on every retry,
 * so the sweeper gives the correction up instead of burning its retries.
 * It extends {@link SandboxUnavailableException} so callers that only know
 * about outages keep their current "stays partial" behavior.
 */
public class SandboxRejectedException extends SandboxUnavailableException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason the sandbox reported.
     * @param message description of the rejection
     */
    public SandboxRejectedException(String message) {
        super(message);
    }
}

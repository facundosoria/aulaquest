package ar.edu.utn.frc.tup.p4.services;

/**
 * Asks the outbox relay for a run (GitHub #358 / Task #14241). Both the
 * scheduled tick and the after-commit wake of {@code OutboxWriter} go through
 * this port, so every relay run in the instance is serialized. Kafka-only:
 * under any other transport no implementation exists and the writer does not
 * wake anything.
 */
public interface OutboxRelayTrigger {

    /**
     * Requests one relay run without waiting for it. Requests coalesce:
     * requests made before the run starts are merged into it, and requests made
     * while a run is executing cause exactly one more run after it. Never sends
     * to Kafka on the calling thread.
     */
    void requestRun();
}

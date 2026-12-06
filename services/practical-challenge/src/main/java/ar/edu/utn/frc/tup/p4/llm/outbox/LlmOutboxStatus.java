package ar.edu.utn.frc.tup.p4.llm.outbox;

/** Lifecycle of an event waiting for llm.events. */
public enum LlmOutboxStatus {
    /** Stored and waiting for Kafka to be enabled or available. */
    PENDING,
    /** Evidence retained until pilot limits or peer contract readiness permit delivery. */
    HELD,
    /** Broker acknowledged the record. */
    PUBLISHED,
    /** Delivery exhausted its bounded retry budget and requires intervention. */
    FAILED
}

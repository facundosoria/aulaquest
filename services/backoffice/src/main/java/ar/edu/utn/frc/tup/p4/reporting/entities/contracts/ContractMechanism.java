package ar.edu.utn.frc.tup.p4.reporting.entities.contracts;

/** How a source theme delivers its data to the Backoffice (S8, HT01). */
public enum ContractMechanism {

    /** Events published on a Kafka topic. */
    KAFKA,

    /** Synchronous REST reads with a service token. */
    REST,

    /** Kafka events plus REST reads for the current state. */
    KAFKA_REST,

    /** The theme sends no data to the Backoffice. */
    NONE
}

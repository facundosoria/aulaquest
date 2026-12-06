package ar.edu.utn.frc.tup.p4.reporting.entities.contracts;

/** Negotiation state of a read contract with a source theme (S8, HT01). */
public enum ContractStatus {

    /** Nothing was requested or agreed yet. */
    PENDING,

    /** The request was sent and the other theme is working on it. */
    IN_PROGRESS,

    /** The request is written and ready to be sent. */
    REQUEST_READY,

    /** Both themes agreed on the contract. */
    AGREED,

    /** No contract is needed with this theme. */
    NO_CONTRACT
}

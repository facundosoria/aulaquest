package ar.edu.utn.frc.tup.p4.engine.toolchain;

/**
 * Something a language needs from the deployment before it may be switched on. A module declares the
 * requirements of its languages in source, so enabling a language whose metadata is not confirmed fails at
 * startup with a clear reason instead of running on an unsafe default.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ActivationRequirement {

    /** A sandbox profile agreed with Sandbox, not the proposed one the module ships. */
    CONFIRMED_SANDBOX_PROFILE,

    /** A published base template repository and a full 40-character commit SHA. */
    PINNED_BASE_TEMPLATE,

    /** The Kafka sandbox mode, because no local server runner exists for the language. */
    KAFKA_SANDBOX_MODE
}

package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

/**
 * How serious a finding of the template validation is.
 */
public enum DiagnosticSeverity {

    /** Blocks the certification when the validation runs in {@code on} mode. */
    ERROR,

    /** The professor should look at it, but it does not block. */
    WARN,

    /** A fact worth recording. */
    INFO
}

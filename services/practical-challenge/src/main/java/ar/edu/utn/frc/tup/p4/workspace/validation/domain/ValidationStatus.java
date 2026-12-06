package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

/**
 * Outcome of the validation of one template version.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ValidationStatus {

    /** No finding worth a warning. */
    VALID,

    /** Valid, with warnings the professor may want to read. */
    VALID_WITH_WARNINGS,

    /** The content is unsafe, malformed or incomplete. */
    INVALID,

    /** The content is sound but asks for something this platform does not support. */
    UNSUPPORTED,

    /** The validation itself failed (provider unreachable, tree too large to list); it can be retried. */
    ERROR;

    /**
     * Tells whether this outcome lets the certification proceed when the validation is enforced.
     * @return true for {@link #VALID} and {@link #VALID_WITH_WARNINGS}
     */
    public boolean allowsCertification() {
        return this == VALID || this == VALID_WITH_WARNINGS;
    }
}

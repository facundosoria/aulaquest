package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

/**
 * What kind of problem a finding is. An infrastructure failure is never reported as invalid content.
 */
@SuppressWarnings("PMD.CommentSize")
public enum DiagnosticCategory {

    /** The repository content is unsafe or malformed. */
    INVALID_CONTENT,

    /** The content asks for something this platform does not run or serve. */
    UNSUPPORTED,

    /** The content is well formed but something the challenge needs is missing. */
    INCOMPLETE_CONFIGURATION,

    /** The validation could not read what it needed: the provider failed, not the template. */
    INFRASTRUCTURE
}

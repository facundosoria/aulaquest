package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

/**
 * The professor has no complete Git authoring identity in Users. It is a
 * business prerequisite, not a dependency failure: the upstream answer was
 * received but it carries no usable account or author email.
 */
public class ProfessorGitNotConfiguredException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the missing-identity failure.
     */
    public ProfessorGitNotConfiguredException() {
        super("The professor has no Git account configured for authoring");
    }
}

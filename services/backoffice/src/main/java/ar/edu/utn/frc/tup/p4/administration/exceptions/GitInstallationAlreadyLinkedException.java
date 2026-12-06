package ar.edu.utn.frc.tup.p4.administration.exceptions;

import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;

import java.io.Serial;

/**
 * Raised when an installation is already owned by another organization.
 */
public class GitInstallationAlreadyLinkedException extends BusinessConflictException {

    /** Serialization version of the exception. */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the installation ownership conflict.
     */
    public GitInstallationAlreadyLinkedException() {
        super("The GitHub installation is already linked to another organization");
    }

    /**
     * Creates the installation ownership conflict after a concurrent insert.
     * @param cause database constraint failure
     */
    public GitInstallationAlreadyLinkedException(Throwable cause) {
        super("The GitHub installation is already linked to another organization", cause);
    }
}

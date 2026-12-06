package ar.edu.utn.frc.tup.p4.administration.entities;

/**
 * Consolidated status of a Git integration. It describes the installation, not
 * the on/off switch: that one is the {@code enabled} flag.
 */
public enum GitIntegrationStatus {

    /** The installation is linked and can operate. */
    ACTIVE,

    /** The installation is not ready to operate. */
    DISABLED
}

package ar.edu.utn.frc.tup.p4.enums;

/**
 * Where the template repository of a practical challenge stands. It exists so
 * the creation of a challenge does not have to wait for the external Git
 * provider: the row is inserted as {@link #PROVISIONING}, the repository is
 * created in the background, and every reader can tell the difference.
 */
public enum ProvisioningStatus {

    /**
     * The row exists but its template repository is still being created.
     */
    PROVISIONING,

    /**
     * The template repository exists and the row points at its version commit.
     */
    READY,

    /**
     * The background creation gave up; a professor may ask for a retry.
     */
    FAILED
}

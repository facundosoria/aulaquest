package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

/**
 * Projection of the two columns a poll of the provisioning of an attempt needs,
 * so the wait never loads the row with its challenge.
 */
@SuppressWarnings("PMD.CommentSize")
public interface AttemptProvisioningState {

    /**
     * Returns the provisioning phase.
     * @return the phase of the row
     */
    ProvisioningStatus getProvisioningStatus();

    /**
     * Returns the stable code of the last failed attempt.
     * @return the code, or null
     */
    String getProvisioningErrorCode();

    /**
     * Returns the bounded names of the facts that changed, when the failure is a context conflict.
     * @return the comma-separated field names, or null
     */
    String getProvisioningErrorFields();
}

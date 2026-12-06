package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import java.util.UUID;
/** Port for confirming a Tema 05 attempt workspace. */
@SuppressWarnings("PMD.CommentSize")
public interface PracticalAttemptStatusClient {

    /** Confirms the remote workspace and its academic context.
     * @param request the attempt identity and context stored by Motor
     */
    void verify(PracticalAttemptCreationRequest request);

    /** Reads Tema 05's provisioning state for an attempt without waiting for the workspace.
     * @param request the attempt identity and context stored by Motor
     * @return current provisioning state and optional remote failure code
     */
    PracticalWorkspaceStatus read(PracticalAttemptCreationRequest request);

    /** Confirms a workspace with the owning organization bound to the service token.
     * @param request the attempt identity and context stored by Motor
     * @param organizationId organization owning the attempt
     */
    default void verify(PracticalAttemptCreationRequest request, UUID organizationId) {
        verify(request);
    }

    /** Reads provisioning state with the owning organization bound to the service token.
     * @param request the attempt identity and context stored by Motor
     * @param organizationId organization owning the attempt
     * @return current provisioning state
     */
    default PracticalWorkspaceStatus read(PracticalAttemptCreationRequest request, UUID organizationId) {
        return read(request);
    }

    /** Applies the idempotent academic activation to the remote attempt.
     * @param request activation identity and the authoritative start/deadline
     * @param organizationId organization owning the attempt
     * @return the first applied activation
     */
    PracticalAttemptActivationResponse activate(
            PracticalAttemptActivationRequest request, UUID organizationId);

    /** Applies the idempotent technical abort to the remote attempt.
     * @param request abort identity and stable reason
     * @param organizationId organization owning the attempt
     * @return the abort acknowledgement
     */
    PracticalAttemptAbortResponse abort(PracticalAttemptAbortRequest request, UUID organizationId);
}

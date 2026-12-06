package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import java.util.UUID;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationResponse;
/** Port for creating an attempt workspace in Tema 05. */
public interface PracticalAttemptProvisioningClient {

    /** Creates the workspace, letting Tema 05 wait for it.
     * @param request attempt and pinned academic context
     * @return remote attempt identity and status returned by Tema 05
     */
    default PracticalAttemptCreationResponse create(PracticalAttemptCreationRequest request) {
        return create(request, false);
    }

    /** Creates the Tema 05 workspace.
     * @param request attempt and pinned academic context
     * @param respondAsync true sends Prefer: respond-async and also accepts a
     *     PROVISIONING answer (async opening only)
     * @return remote attempt identity and status returned by Tema 05
     */
    PracticalAttemptCreationResponse create(PracticalAttemptCreationRequest request, boolean respondAsync);

    /** Creates a workspace with the owning organization bound to the service token.
     * @param request attempt and pinned academic context
     * @param respondAsync whether to allow asynchronous provisioning
     * @param organizationId organization owning the attempt
     * @return remote attempt identity and status
     */
    default PracticalAttemptCreationResponse create(
            PracticalAttemptCreationRequest request, boolean respondAsync, UUID organizationId) {
        return create(request, respondAsync);
    }
}

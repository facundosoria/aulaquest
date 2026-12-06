package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;

/**
 * Durable request to revoke an item credited for an incomplete purchase.
 */
public interface ItemRevokeClient {

    /**
     * Appends revocation in the caller transaction, without remote I/O.
     *
     * @param routing internal order routing
     * @param request external order and account identity
     */
    void requestRevoke(SagaRouting routing, ItemRevokeRequestedPayloadDto request);
}

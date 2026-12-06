package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;

import java.util.UUID;

/**
 * Client for querying a coin hold's current status from the Banco
 * microservice ({@code GET /api/accounting/holds/{holdId}}, read-only,
 * contingency only). Plain interface with no Spring annotations (HD1),
 * segregated from {@link BankHoldClient} (command/query separation): this
 * interface exposes no method that mutates a hold.
 */
public interface BankHoldQueryClient {

    /**
     * Queries Banco for the current status of the given hold. Implementations
     * MUST map the wire {@code status} through
     * {@link ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus#fromWireCode(String)}
     * and MUST log exactly one {@code WARN} (containing the {@code holdId}
     * and the raw wire code) when that resolution yields
     * {@link ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus#UNKNOWN}.
     *
     * @param holdId Banco-issued identifier of the hold to query
     * @param organizationId organization owning the persisted order
     * @return the hold's current status, never {@code null}
     * @throws IllegalArgumentException when {@code holdId} is {@code null}
     *         or blank
     * @throws NullPointerException when {@code organizationId} is {@code null}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException
     *         when Banco does not know the given {@code holdId}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException
     *         when Banco does not answer within the call's bound or is
     *         otherwise unavailable
     */
    BankHoldStatusResponseDto getHoldStatus(String holdId, UUID organizationId);

    /**
     * Queries Banco for the hold backing a Market order.
     *
     * @param courseId cohort identifier
     * @param studentId student identifier
     * @param orderId Market order identifier (wire format, e.g. bankOrderId)
     * @param organizationId organization owning the persisted order
     * @return the hold's current status, never {@code null}
     * @throws IllegalArgumentException when any argument is null or blank
     * @throws NullPointerException when {@code organizationId} is {@code null}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException
     *         when Banco does not know a hold for the given order (404)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException
     *         when Banco does not answer or is otherwise unavailable
     */
    BankHoldStatusResponseDto getHoldByOrder(String courseId, String studentId, String orderId, UUID organizationId);
}

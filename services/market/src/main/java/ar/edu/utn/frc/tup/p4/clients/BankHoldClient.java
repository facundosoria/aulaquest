package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;

import java.util.UUID;

/**
 * Client for requesting a coin hold from the Banco microservice (Groups
 * 08/12). Command-only, fire-and-forget port (US-138 T07, D1): every method
 * writes the command and returns immediately. Banco's answer arrives later,
 * asynchronously, through {@code AccountingHoldEventHandler} (Kafka consumer
 * or, under the {@code mock} transport, the in-process loopback), which
 * calls the matching {@code OrderHoldService} or
 * {@code OrderConfirmationService} seam.
 */
public interface BankHoldClient {

    /**
     * Issues a hold-request command to Banco. Implementations MUST NOT
     * block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the hold command to send
     */
    void requestHold(SagaRouting routing, BankHoldRequestDto request);

    /**
     * Issues a release command for a previously granted hold. Implementations
     * MUST NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the release command to send
     */
    void releaseHold(SagaRouting routing, BankHoldReleaseRequestDto request);

    /**
     * Issues a release command with a caller-chosen event identifier, so the
     * caller can record it in the same transaction as the command and later
     * match the answer to it ({@code correlation_id}). Implementations MUST
     * NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the release command to send
     * @param eventId the event identifier to use, or {@code null} to
     *                generate a new one
     */
    void releaseHold(SagaRouting routing, BankHoldReleaseRequestDto request, UUID eventId);

    /**
     * Issues a confirm command for the coin debit on a previously granted
     * hold. Implementations MUST NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the confirm command to send
     */
    void confirmHold(SagaRouting routing, BankHoldConfirmRequestDto request);

    /**
     * Issues a confirm command with a caller-chosen event identifier, so the
     * caller can record it in the same transaction as the command and later
     * match the answer to it ({@code correlation_id}). Implementations MUST
     * NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the confirm command to send
     * @param eventId the event identifier to use, or {@code null} to
     *                generate a new one
     */
    void confirmHold(SagaRouting routing, BankHoldConfirmRequestDto request, UUID eventId);

    /**
     * Issues an increase command that raises a previously granted hold to a
     * new total (US-9472 T02). Implementations MUST NOT block waiting for an
     * answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the increase command to send
     */
    void increaseHold(SagaRouting routing, BankHoldIncreaseRequestDto request);

    /**
     * Issues an expiry extension command that prolongs the lifetime of all
     * unexpired pending holds for a collective goal (US-9477 T01 / Task-9551).
     * Implementations MUST NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the hold expiry extension command to send
     */
    default void extendHoldsExpiry(SagaRouting routing, HoldExpiryExtendRequestDto request) {
        extendHoldsExpiry(routing, request, null);
    }

    /**
     * Issues an expiry extension command that prolongs the lifetime of all
     * unexpired pending holds for a collective goal (US-9477 T01 / Task-9551),
     * reusing an existing eventId for deduplication upon recovery
     * (US-9477 T03 / Task-9553). Implementations MUST NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the hold expiry extension command to send
     * @param eventId the event identifier to reuse, or {@code null}
     *                to generate a new one
     */
    void extendHoldsExpiry(SagaRouting routing, HoldExpiryExtendRequestDto request, UUID eventId);

    /**
     * Issues a collective purchase confirmation command to Banco to debit
     * all participating holds atomically (US-9475 T03, DEC-029).
     * Implementations MUST NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the collective confirm command to send
     */
    default void confirmCollectivePurchase(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request) {
        confirmCollectivePurchase(routing, request, null);
    }

    /**
     * Issues a collective purchase confirmation command to Banco to debit
     * all participating holds atomically, reusing an existing eventId for
     * deduplication upon recovery (US-9475 T03, DEC-029, tpi-market#242).
     * Implementations MUST NOT block waiting for an answer.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the collective confirm command to send
     * @param eventId the event identifier to reuse, or {@code null}
     *                to generate a new one
     */
    void confirmCollectivePurchase(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request, UUID eventId);
}

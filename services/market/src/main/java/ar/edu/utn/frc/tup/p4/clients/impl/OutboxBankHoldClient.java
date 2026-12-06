package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Kafka-transport {@link BankHoldClient} implementation (US-138 T07, design
 * D1, KD4, KD5; bank-hold spec). Writes to {@code outbox_events} instead of
 * issuing a synchronous call, inside the caller's active transaction;
 * delivery happens later, asynchronously, through {@code OutboxRelayJob}.
 * The confirm and release commands carry {@code correlationId}, filled here
 * with the envelope's own {@code eventId} (design Interfaces: "The port
 * fills correlationId"); services build those DTOs with {@code null}. Under
 * the {@code mock} transport, {@code MockBankHoldClient} reuses this class's
 * package-visible {@code append*} methods directly instead of the interface
 * methods, so the same outbox row is always written and its {@code eventId}
 * is available for the mock loopback's correlation (KD1).
 */
@Component
@RequiredArgsConstructor
public class OutboxBankHoldClient implements BankHoldClient {

    /**
     * Domain command type carried by the hold-request outbox row and envelope.
     */
    static final String EVENT_TYPE_CREATE = "HOLD_CREATE_REQUESTED";

    /**
     * Domain command type carried by the confirm outbox row and envelope.
     */
    static final String EVENT_TYPE_CONFIRM = "HOLD_CONFIRM_REQUESTED";

    /**
     * Domain command type carried by the release outbox row and envelope.
     */
    public static final String EVENT_TYPE_RELEASE = "HOLD_RELEASE_REQUESTED";

    /**
     * Domain command type carried by the increase outbox row and envelope
     * (US-9472 T02).
     */
    static final String EVENT_TYPE_INCREASE = "HOLD_INCREASE_REQUESTED";

    /**
     * Domain command type carried by the hold-expiry-extension outbox row
     * and envelope (US-9477 T01 / Task-9551).
     */
    public static final String EVENT_TYPE_EXTEND = "HOLD_EXPIRY_EXTEND_REQUESTED";

    /**
     * Domain command type carried by the collective confirm outbox row
     * and envelope (US-9475 T03, DEC-029).
     */
    public static final String EVENT_TYPE_COLLECTIVE_CONFIRM = "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED";

    /**
     * Producing service identifier for every published envelope.
     */
    static final String PRODUCER = "market-service";

    /**
     * Fixed schema contract version for a manually-assembled envelope
     * (confirm/release), matching {@link EventEnvelope#of}'s default.
     */
    private static final int EVENT_VERSION = 1;

    /**
     * Shared writer serializing and persisting the outbox row.
     */
    private final OutboxWriter outboxWriter;

    /**
     * Externalized saga topic map (KD1).
     */
    private final MessagingProperties messagingProperties;

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestHold(SagaRouting routing, BankHoldRequestDto request) {
        append(routing, request);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmHold(SagaRouting routing, BankHoldConfirmRequestDto request) {
        appendConfirm(routing, request);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmHold(SagaRouting routing, BankHoldConfirmRequestDto request, UUID eventId) {
        appendConfirm(routing, request, eventId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void releaseHold(SagaRouting routing, BankHoldReleaseRequestDto request) {
        appendRelease(routing, request);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void releaseHold(SagaRouting routing, BankHoldReleaseRequestDto request, UUID eventId) {
        appendRelease(routing, request, eventId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void increaseHold(SagaRouting routing, BankHoldIncreaseRequestDto request) {
        appendIncrease(routing, request);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void extendHoldsExpiry(SagaRouting routing, HoldExpiryExtendRequestDto request) {
        appendExtend(routing, request, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void extendHoldsExpiry(SagaRouting routing, HoldExpiryExtendRequestDto request, UUID eventId) {
        appendExtend(routing, request, eventId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmCollectivePurchase(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request) {
        appendCollectiveConfirm(routing, request, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmCollectivePurchase(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request,
                                          UUID eventId) {
        appendCollectiveConfirm(routing, request, eventId);
    }

    /**
     * Builds and persists the hold-request outbox row, returning its
     * {@code eventId} so a mock-transport loopback can correlate its
     * synthetic reply to this exact command (KD1, KD4). The request carries
     * no {@code correlationId} field: {@code HOLD_CREATED}/{@code HOLD_REJECTED}
     * resolve back to this row directly via {@code aggregate_id} (D5).
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the hold command to persist
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID append(SagaRouting routing, BankHoldRequestDto request) {
        EventEnvelope<BankHoldRequestDto> envelope = EventEnvelope.of(EVENT_TYPE_CREATE, PRODUCER, request);
        return outboxWriter.append(topic(), routing, envelope);
    }

    /**
     * Builds and persists the confirm outbox row, filling {@code correlationId}
     * with the envelope's own {@code eventId} before serializing (design
     * Interfaces).
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the confirm command to persist, built with a {@code null}
     *                {@code correlationId} by the caller
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendConfirm(SagaRouting routing, BankHoldConfirmRequestDto request) {
        return appendConfirm(routing, request, null);
    }

    /**
     * Builds and persists the confirm outbox row with an optional
     * caller-chosen {@code eventId}, so the caller can record it before the
     * answer arrives.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the confirm command to persist
     * @param givenEventId event identifier to use, or {@code null} to
     *                     generate a new one
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendConfirm(SagaRouting routing, BankHoldConfirmRequestDto request, UUID givenEventId) {
        UUID eventId = givenEventId != null ? givenEventId : UUID.randomUUID();
        BankHoldConfirmRequestDto filled = new BankHoldConfirmRequestDto(eventId.toString(), request.holdId(),
                request.settlement());
        EventEnvelope<BankHoldConfirmRequestDto> envelope = new EventEnvelope<>(eventId, EVENT_TYPE_CONFIRM,
                EVENT_VERSION, Instant.now(), PRODUCER, filled);
        return outboxWriter.append(topic(), routing, envelope);
    }

    /**
     * Builds and persists the release outbox row, filling {@code correlationId}
     * with the envelope's own {@code eventId} before serializing (design
     * Interfaces).
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the release command to persist, built with a {@code null}
     *                {@code correlationId} by the caller
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendRelease(SagaRouting routing, BankHoldReleaseRequestDto request) {
        return appendRelease(routing, request, null);
    }

    /**
     * Builds and persists the release outbox row with an optional
     * caller-chosen {@code eventId}, so the caller can record it before the
     * answer arrives.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the release command to persist
     * @param givenEventId event identifier to use, or {@code null} to
     *                     generate a new one
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendRelease(SagaRouting routing, BankHoldReleaseRequestDto request, UUID givenEventId) {
        UUID eventId = givenEventId != null ? givenEventId : UUID.randomUUID();
        BankHoldReleaseRequestDto filled = new BankHoldReleaseRequestDto(eventId.toString(), request.holdId(),
                request.releaseReason());
        EventEnvelope<BankHoldReleaseRequestDto> envelope = new EventEnvelope<>(eventId, EVENT_TYPE_RELEASE,
                EVENT_VERSION, Instant.now(), PRODUCER, filled);
        return outboxWriter.append(topic(), routing, envelope);
    }

    /**
     * Builds and persists the increase outbox row, returning its
     * {@code eventId} so a mock-transport loopback can correlate its
     * synthetic reply (KD1). Like the create command, the payload carries
     * no {@code correlationId}: {@code HOLD_INCREASED}/{@code HOLD_REJECTED}
     * resolve back to this row through the envelope's {@code eventId}.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the increase command to persist
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendIncrease(SagaRouting routing, BankHoldIncreaseRequestDto request) {
        EventEnvelope<BankHoldIncreaseRequestDto> envelope = EventEnvelope.of(EVENT_TYPE_INCREASE, PRODUCER, request);
        return outboxWriter.append(topic(), routing, envelope);
    }

    /**
     * Builds and persists the hold-expiry-extension outbox row, returning its
     * {@code eventId} so a mock-transport loopback can correlate its
     * synthetic reply (KD1). Like create and increase commands, the payload
     * carries no {@code correlationId}: {@code HOLDS_EXPIRY_EXTENDED} and
     * {@code HOLD_REJECTED} resolve back to this row through the envelope's
     * {@code eventId}.
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the hold expiry extension command to persist
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendExtend(SagaRouting routing, HoldExpiryExtendRequestDto request) {
        return appendExtend(routing, request, null);
    }

    /**
     * Builds and persists the hold-expiry-extension outbox row with an optional
     * reusable {@code eventId} for deduplicated recovery (US-9477 T03 / Task-9553).
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the hold expiry extension command to persist
     * @param eventId reusable event identifier, or null to generate a new one
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendExtend(SagaRouting routing, HoldExpiryExtendRequestDto request, UUID eventId) {
        UUID id = eventId != null ? eventId : UUID.randomUUID();
        EventEnvelope<HoldExpiryExtendRequestDto> envelope = new EventEnvelope<>(
                id, EVENT_TYPE_EXTEND, EVENT_VERSION, Instant.now(), PRODUCER, request);
        return outboxWriter.append(topic(), routing, envelope);
    }

    /**
     * Builds and persists the collective-purchase confirm outbox row, returning
     * its {@code eventId} so a mock-transport loopback can correlate its
     * synthetic reply (KD1). Like create, increase and extend commands, the
     * payload carries no {@code correlationId}: Accounting correlates solely
     * through the envelope's {@code eventId} (DEC-029, tpi-market#242).
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the collective confirm command to persist
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendCollectiveConfirm(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request) {
        return appendCollectiveConfirm(routing, request, null);
    }

    /**
     * Builds and persists the collective-purchase confirm outbox row with an
     * optional reusable {@code eventId} for deduplicated recovery
     * (US-9475 T03, DEC-029, tpi-market#242).
     *
     * @param routing routing context; {@link SagaRouting#aggregateId()} fills
     *                the outbox row's {@code aggregate_id}
     * @param request the collective confirm command to persist
     * @param eventId reusable event identifier, or null to generate a new one
     * @return the persisted row's id, i.e. the envelope's {@code eventId}
     */
    UUID appendCollectiveConfirm(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request, UUID eventId) {
        UUID id = eventId != null ? eventId : UUID.randomUUID();
        EventEnvelope<BankCollectivePurchaseConfirmRequestDto> envelope = new EventEnvelope<>(
                id, EVENT_TYPE_COLLECTIVE_CONFIRM, EVENT_VERSION, Instant.now(),
                PRODUCER, request);
        return outboxWriter.append(topic(), routing, envelope);
    }

    /**
     * Resolves the externalized Accounting command topic (KD1).
     *
     * @return the accounting hold commands topic
     */
    private String topic() {
        return messagingProperties.getTopics().getAccountingHoldsCommands();
    }
}

package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Mock-transport {@code @Primary} decorator over {@link BankHoldClient}
 * (US-138 T07, design KD2, KD14; bank-hold "Mock confirm-hold sentinels",
 * order-confirmation "Mock Banco confirm behavior"). Always writes the same
 * outbox row {@link OutboxBankHoldClient} would (KD1), then hands the reply
 * to {@link LoopbackDispatcher}: after commit, off the request thread, the
 * command row is marked {@code processed} and a synthetic reply is routed
 * through the exact same {@link AccountingHoldEventHandler} seam a real
 * {@code accounting.events} consumer would use. {@link MockBankBalances}
 * keeps every pending hold, so {@link #confirmHold} can answer
 * {@code HOLD_CONFIRMED} with the held amount (KD14). Like Accounting, a
 * hold that is not a direct purchase is one per account and order, and
 * honors {@code ttl_seconds} (US-9472 T06).
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockBankHoldClient implements BankHoldClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockBankHoldClient.class);

    /**
     * Prefix for a mock-generated {@code holdId}.
     */
    private static final String HOLD_ID_PREFIX = "hld-mock-";

    /**
     * Default hold time-to-live, in seconds, for a mock-granted hold.
     */
    private static final long DEFAULT_TTL_SECONDS = 300L;

    /**
     * Order type whose hold is one per order and ignores {@code ttl_seconds},
     * as in Accounting (US-9472 T06).
     */
    private static final String DIRECT_PURCHASE_ORDER_TYPE = "DIRECT_PURCHASE";

    /**
     * Separator between the order and the account in the id of a hold that
     * is one per account and order (US-9472 T06).
     */
    private static final String HOLD_ID_SEPARATOR = "-";

    /**
     * Separator between the student and the course in the name the account
     * UUID of such a hold is derived from (US-9472 T06).
     */
    private static final String ACCOUNT_SEPARATOR = ":";

    /**
     * Producing service identifier for every synthetic reply envelope, also
     * used by {@link MockBankDeactivationSimulator}.
     */
    static final String PRODUCER = "accounting-service";

    /**
     * Student ID reserved for simulating an insufficient-funds rejection in tests.
     */
    public static final String INSUFFICIENT_FUNDS_STUDENT_ID = "00000000-0000-4000-a000-000000000011";

    /**
     * Student ID reserved for simulating a rejection with an unrecognized
     * Banco code in tests.
     */
    public static final String UNKNOWN_REJECTION_STUDENT_ID = "00000000-0000-4000-a000-000000000012";

    /**
     * Banco rejection code returned for {@link #UNKNOWN_REJECTION_STUDENT_ID},
     * exercising HD5's fallback.
     */
    private static final String UNKNOWN_REJECTION_CODE = "ACCOUNT_FROZEN";

    /**
     * Student ID reserved for simulating a Banco timeout/unavailability in tests.
     */
    public static final String BANK_TIMEOUT_STUDENT_ID = "00000000-0000-4000-a000-000000000013";

    /**
     * Hold ID reserved for simulating a {@code releaseHold} failure in tests (D6).
     */
    public static final String RELEASE_UNAVAILABLE_HOLD_ID = "hld-mock-release-unavailable";

    /**
     * Banco rejection code returned when {@link #RELEASE_UNAVAILABLE_HOLD_ID}
     * answers a release with {@code HOLD_REJECTED}.
     */
    private static final String RELEASE_UNAVAILABLE_CODE = "RELEASE_UNAVAILABLE";

    /**
     * Student ID reserved for simulating a Banco confirm timeout/unavailability
     * in tests (US-138 T05, CD2): the mock never replies, leaving the order at
     * {@code ITEM_PROVISIONED}.
     */
    public static final String CONFIRM_UNAVAILABLE_STUDENT_ID = "00000000-0000-4000-a000-000000000014";

    /**
     * Student ID reserved for simulating a Banco confirm {@code Failed}
     * answer in tests (US-138 T05, CD2).
     */
    public static final String CONFIRM_FAILED_STUDENT_ID = "00000000-0000-4000-a000-000000000015";

    /**
     * Banco failure code returned for {@link #CONFIRM_FAILED_STUDENT_ID},
     * matching {@code AccountingHoldEventHandler}'s expected D6 trigger.
     */
    private static final String CONFIRM_FAILED_REASON_CODE = "INVALID_HOLD_STATE";

    /**
     * Envelope {@code eventType} shared by every rejection reply this
     * loopback synthesizes.
     */
    private static final String EVENT_TYPE_HOLD_REJECTED = "HOLD_REJECTED";

    /**
     * Accounting rejection code for a second hold with the same account and
     * {@code order_id}, whatever the status of the first one.
     */
    private static final String HOLD_ALREADY_EXISTS_CODE = "HOLD_ALREADY_EXISTS";

    /**
     * Accounting rejection code for an increase of a hold the mock never
     * granted (US-9472 T02).
     */
    private static final String HOLD_NOT_FOUND_CODE = "HOLD_NOT_FOUND";

    /**
     * Accounting rejection code for an increase whose new total is not above
     * the held amount (US-9472 T02).
     */
    private static final String INVALID_AMOUNT_CODE = "INVALID_AMOUNT";

    /**
     * Accounting rejection code for an increase the configured balance cannot
     * cover (US-9472 T02).
     */
    private static final String INSUFFICIENT_BALANCE_CODE = "INSUFFICIENT_BALANCE";

    /**
     * Accounting rejection code for a collective charge whose holds are not
     * all pending or do not add up to the expected total (US-9474 T02).
     */
    private static final String HOLD_SET_MISMATCH_CODE = "HOLD_SET_MISMATCH";

    /**
     * Rejection code of the {@code reject} sentinel (US-9475 T03).
     */
    private static final String STUDENT_UNENROLLED_CODE = "STUDENT_UNENROLLED";
    /**
     * Accounting rejection code when an expiry extension has an invalid TTL
     * (US-9477 T01 / Task-9551).
     */
    private static final String INVALID_TTL_CODE = "INVALID_TTL";

    /**
     * Accounting rejection code when an expiry extension command is malformed
     * (US-9477 T01 / Task-9551).
     */
    private static final String MALFORMED_COMMAND_CODE = "MALFORMED_COMMAND";

    /**
     * Envelope {@code eventType} for an extended holds expiry reply
     * (US-9477 T01 / Task-9551).
     */
    private static final String EVENT_TYPE_HOLDS_EXPIRY_EXTENDED = "HOLDS_EXPIRY_EXTENDED";

    /**
     * Pattern matching a canonical 36-character hexadecimal UUID string.
     */
    private static final Pattern CANONICAL_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /**
     * Maximum time in seconds to wait on a collective delivery gate before timing out.
     */
    private static final long COLLECTIVE_DELIVERY_GATE_TIMEOUT_SECONDS = 15;

    /**
     * Optional gate to pause collective reply delivery before evaluating
     * hold balances (e.g. to simulate a concurrent account deactivation).
     */
    private static final AtomicReference<CountDownLatch> COLLECTIVE_DELIVERY_GATE =
            new AtomicReference<>(new CountDownLatch(0));

    /**
     * Delegate performing the actual outbox write (KD1); its concrete type,
     * rather than the interface, exposes {@code append*} methods so this
     * loopback can correlate its reply to the exact row it wrote.
     */
    private final OutboxBankHoldClient delegate;

    /**
     * Dispatcher handing the post-commit delivery to the loopback executor (KD2).
     */
    private final LoopbackDispatcher loopbackDispatcher;

    /**
     * Repository used to mark the delivered command row processed.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Programmatic transaction boundary: a distinct short transaction for
     * marking the row processed.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Shared seam the synthetic reply is routed through, exactly like a real consumer.
     */
    private final AccountingHoldEventHandler accountingHoldEventHandler;

    /**
     * Configurable coin balances and the pending holds: a hold is rejected
     * when funds are short.
     */
    private final MockBankBalances balances;

    /**
     * Seam the synthetic answer to a collective charge is routed through
     * (US-9474 T02), exactly like a real consumer.
     */
    private final AccountingCollectivePurchaseEventHandler collectivePurchaseEventHandler;

    /**
     * Application clock used to timestamp delivery of outbox rows.
     */
    @Autowired(required = false)
    private Clock clock = Clock.systemUTC();

    /**
     * Sets the clock used for timestamping outbox row delivery.
     *
     * @param appClock clock instance
     */
    void setClock(Clock appClock) {
        this.clock = appClock != null ? appClock : Clock.systemUTC();
    }

    /**
     * Builds the client with its collaborators. Both handlers are injected
     * {@code @Lazy}: they sit on cycles back to this {@code @Primary} bean
     * (e.g. {@code OrderHoldServiceImpl -> BankHoldClient ->
     * AccountingHoldEventHandler -> OrderHoldService}), and are not needed
     * before the first post-commit delivery, well after context startup.
     *
     * @param delegateClient delegate performing the outbox write
     * @param dispatcher dispatcher for the post-commit delivery
     * @param repository repository used to mark the row processed
     * @param txTemplate short-transaction boundary
     * @param eventHandler shared seam the synthetic reply is routed through
     * @param mockBalances configurable coin balances
     * @param collectiveHandler shared seam the collective answer goes through
     */
    @Autowired
    public MockBankHoldClient(OutboxBankHoldClient delegateClient, LoopbackDispatcher dispatcher,
            OutboxEventRepository repository, TransactionTemplate txTemplate,
            @Lazy AccountingHoldEventHandler eventHandler, MockBankBalances mockBalances,
            @Lazy AccountingCollectivePurchaseEventHandler collectiveHandler) {
        this.delegate = delegateClient;
        this.loopbackDispatcher = dispatcher;
        this.outboxEventRepository = repository;
        this.transactionTemplate = txTemplate;
        this.accountingHoldEventHandler = eventHandler;
        this.balances = mockBalances;
        this.collectivePurchaseEventHandler = collectiveHandler;
    }

    /**
     * Test-convenience constructor omitting the collective charge handler.
     *
     * @param delegateClient delegate performing the outbox write
     * @param dispatcher dispatcher for the post-commit delivery
     * @param repository repository used to mark the row processed
     * @param txTemplate short-transaction boundary
     * @param eventHandler shared seam the synthetic reply is routed through
     * @param mockBalances configurable coin balances
     */
    public MockBankHoldClient(OutboxBankHoldClient delegateClient, LoopbackDispatcher dispatcher,
            OutboxEventRepository repository, TransactionTemplate txTemplate,
            @Lazy AccountingHoldEventHandler eventHandler, MockBankBalances mockBalances) {
        this(delegateClient, dispatcher, repository, txTemplate, eventHandler, mockBalances, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestHold(SagaRouting routing, BankHoldRequestDto request) {
        UUID rowId = delegate.append(routing, request);
        LOGGER.info("[MOCK] Requesting coin hold: aggregateId={}, studentId={}, amount={}",
                routing.aggregateId(), routing.studentId(), request.amount());
        loopbackDispatcher.afterCommit(() -> deliverHoldReply(rowId, routing, request));
    }

    /**
     * Runs on the loopback executor, strictly after commit: marks the
     * command row processed, then routes a synthetic reply through
     * {@link AccountingHoldEventHandler#handle}, exactly like a real consumer.
     *
     * @param rowId identifier of the hold-request outbox row just committed
     * @param routing routing context, for the sentinel check and logging
     * @param request the original hold request, for the granted amount
     */
    private void deliverHoldReply(UUID rowId, SagaRouting routing, BankHoldRequestDto request) {
        markProcessed(rowId);
        String studentId = routing.studentId();
        String correlationId = rowId.toString();

        if (BANK_TIMEOUT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Timeout/unavailability simulated for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), "HOLD_EXPIRED",
                    new HoldEventDto(correlationId, null, null, null, null, null)));
            return;
        }
        if (INSUFFICIENT_FUNDS_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Insufficient funds simulated for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, "INSUFFICIENT_FUNDS",
                            "[MOCK] insufficient funds", null)));
            return;
        }
        if (MockAccountingEquipSummaryClient.NO_ACCOUNT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Account not found simulated for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, "ACCOUNT_NOT_FOUND",
                            "[MOCK] account not found", null)));
            return;
        }
        if (UNKNOWN_REJECTION_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Unrecognized Banco rejection code simulated for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, UNKNOWN_REJECTION_CODE,
                            "[MOCK] unrecognized rejection", null)));
            return;
        }

        // DIRECT_PURCHASE is exempt on purpose (its tests re-request
        // the same order); real Accounting has no such exemption.
        boolean onePerAccountAndOrder = !DIRECT_PURCHASE_ORDER_TYPE.equals(request.orderType());
        if (onePerAccountAndOrder
                && balances.hasHeldOrder(studentId, request.courseId(), request.orderId(), correlationId)) {
            LOGGER.warn("[MOCK] Hold already exists for the account and order: aggregateId={}, orderId={}",
                    routing.aggregateId(), request.orderId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, HOLD_ALREADY_EXISTS_CODE,
                            "[MOCK] hold already exists for this account and order", null)));
            return;
        }
        String holdId = holdIdOf(request);
        Instant expiresAt = Instant.now().plusSeconds(ttlOf(request));
        if (!balances.tryReserve(holdId, studentId, request.courseId(), request.amount(),
                request.orderId(), expiresAt, request.orderType(), routing.organizationId())) {
            LOGGER.warn("[MOCK] Configured balance too low for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, "INSUFFICIENT_FUNDS",
                            "[MOCK] insufficient funds", null)));
            return;
        }
        if (onePerAccountAndOrder) {
            balances.recordHeldOrder(studentId, request.courseId(), request.orderId(), correlationId);
        }
        LOGGER.info("[MOCK] Hold granted: aggregateId={}, holdId={}", routing.aggregateId(), holdId);
        accountingHoldEventHandler.handle(envelope(routing.organizationId(), "HOLD_CREATED",
                new HoldEventDto(correlationId, holdId, expiresAt, null, null, null)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmHold(SagaRouting routing, BankHoldConfirmRequestDto request) {
        UUID rowId = delegate.appendConfirm(routing, request);
        LOGGER.info("[MOCK] Confirming hold: aggregateId={}, studentId={}, holdId={}",
                routing.aggregateId(), routing.studentId(), request.holdId());
        loopbackDispatcher.afterCommit(() -> deliverConfirmReply(rowId, routing, request));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmHold(SagaRouting routing, BankHoldConfirmRequestDto request, UUID eventId) {
        if (eventId == null) {
            confirmHold(routing, request);
            return;
        }
        UUID rowId = delegate.appendConfirm(routing, request, eventId);
        LOGGER.info("[MOCK] Confirming hold: aggregateId={}, studentId={}, holdId={}",
                routing.aggregateId(), routing.studentId(), request.holdId());
        loopbackDispatcher.afterCommit(() -> deliverConfirmReply(rowId, routing, request));
    }

    /**
     * Runs on the loopback executor, strictly after commit: marks the
     * command row processed, then routes a synthetic reply through
     * {@link AccountingHoldEventHandler#handle} â€” except for
     * {@link #CONFIRM_UNAVAILABLE_STUDENT_ID}, which has no wire reply to
     * simulate (design "Mock sentinel -> reply": no reply, the order stays
     * at {@code ITEM_PROVISIONED}).
     *
     * @param rowId identifier of the confirm-command outbox row just committed
     * @param routing routing context, for the sentinel check and logging
     * @param request the original confirm request, for {@code holdId}
     */
    private void deliverConfirmReply(UUID rowId, SagaRouting routing, BankHoldConfirmRequestDto request) {
        markProcessed(rowId);
        String studentId = routing.studentId();
        String correlationId = rowId.toString();

        if (CONFIRM_UNAVAILABLE_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Confirm timeout/unavailability simulated for aggregateId={}", routing.aggregateId());
            return;
        }
        if (CONFIRM_FAILED_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Confirm failure simulated for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, request.holdId(), null, CONFIRM_FAILED_REASON_CODE,
                            "[MOCK] confirm failed", null)));
            return;
        }

        BigDecimal amount = balances.amountOf(request.holdId()).orElse(BigDecimal.ZERO);
        balances.confirm(request.holdId());
        LOGGER.info("[MOCK] Hold confirmed: aggregateId={}", routing.aggregateId());
        accountingHoldEventHandler.handle(envelope(routing.organizationId(), "HOLD_CONFIRMED",
                new HoldEventDto(correlationId, request.holdId(), null, null, null, amount)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void releaseHold(SagaRouting routing, BankHoldReleaseRequestDto request) {
        UUID rowId = delegate.appendRelease(routing, request);
        loopbackDispatcher.afterCommit(() -> deliverReleaseReply(rowId, routing, request));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void releaseHold(SagaRouting routing, BankHoldReleaseRequestDto request, UUID eventId) {
        if (eventId == null) {
            releaseHold(routing, request);
            return;
        }
        UUID rowId = delegate.appendRelease(routing, request, eventId);
        loopbackDispatcher.afterCommit(() -> deliverReleaseReply(rowId, routing, request));
    }

    /**
     * Runs on the loopback executor, strictly after commit: marks the
     * command row processed, then routes a synthetic reply through
     * {@link AccountingHoldEventHandler#handle}.
     *
     * @param rowId identifier of the release-command outbox row just committed
     * @param routing routing context
     * @param request the original release request, for {@code holdId}
     */
    private void deliverReleaseReply(UUID rowId, SagaRouting routing, BankHoldReleaseRequestDto request) {
        markProcessed(rowId);
        String correlationId = rowId.toString();

        if (RELEASE_UNAVAILABLE_HOLD_ID.equalsIgnoreCase(request.holdId())) {
            LOGGER.warn("[MOCK] Hold release unavailable: holdId={}, reasonCode={}",
                    request.holdId(), request.releaseReason());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, request.holdId(), null, RELEASE_UNAVAILABLE_CODE,
                            "[MOCK] release unavailable", null)));
            return;
        }

        balances.release(request.holdId());
        LOGGER.info("[MOCK] Hold released: holdId={}, reasonCode={}", request.holdId(), request.releaseReason());
        accountingHoldEventHandler.handle(envelope(routing.organizationId(), "HOLD_RELEASED",
                new HoldEventDto(correlationId, request.holdId(), null, null, null, null)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void increaseHold(SagaRouting routing, BankHoldIncreaseRequestDto request) {
        UUID rowId = delegate.appendIncrease(routing, request);
        LOGGER.info("[MOCK] Increasing hold: aggregateId={}, holdId={}, newTotalAmount={}",
                routing.aggregateId(), request.holdId(), request.newTotalAmount());
        loopbackDispatcher.afterCommit(() -> deliverIncreaseReply(rowId, routing, request));
    }

    /**
     * Runs on the loopback executor, strictly after commit: marks the
     * command row processed, then routes {@code HOLD_INCREASED} or the
     * matching {@code HOLD_REJECTED} through
     * {@link AccountingHoldEventHandler#handle} (US-9472 T02). Only the
     * difference to the new total is taken from the balance, and a later
     * confirm answers with the new total (KD14).
     *
     * @param rowId identifier of the increase-command outbox row just committed
     * @param routing routing context
     * @param request the original increase request
     */
    private void deliverIncreaseReply(UUID rowId, SagaRouting routing, BankHoldIncreaseRequestDto request) {
        markProcessed(rowId);
        String correlationId = rowId.toString();
        String holdId = request.holdId();
        BigDecimal newTotal = request.newTotalAmount();
        BigDecimal held = balances.amountOf(holdId).orElse(null);

        String rejection = null;
        if (held == null) {
            rejection = HOLD_NOT_FOUND_CODE;
        } else if (newTotal.compareTo(held) <= 0) {
            rejection = INVALID_AMOUNT_CODE;
        } else if (!balances.tryIncrease(holdId, newTotal)) {
            rejection = INSUFFICIENT_BALANCE_CODE;
        }
        if (rejection != null) {
            LOGGER.warn("[MOCK] Hold increase rejected: holdId={}, reason={}", holdId, rejection);
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, holdId, null, rejection, "[MOCK] increase rejected", null)));
            return;
        }

        LOGGER.info("[MOCK] Hold increased: holdId={}, newTotalAmount={}", holdId, newTotal);
        accountingHoldEventHandler.handle(envelope(routing.organizationId(), "HOLD_INCREASED",
                new HoldEventDto(correlationId, holdId, null, null, null, newTotal)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void extendHoldsExpiry(SagaRouting routing, HoldExpiryExtendRequestDto request) {
        UUID rowId = delegate.appendExtend(routing, request);
        LOGGER.info("[MOCK] Requesting hold expiry extension: aggregateId={}, orderId={}, newExpiresAt={}",
                routing.aggregateId(), request.orderId(), request.newExpiresAt());
        loopbackDispatcher.afterCommit(() -> deliverExtendReply(rowId, routing, request));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void extendHoldsExpiry(SagaRouting routing, HoldExpiryExtendRequestDto request, UUID eventId) {
        if (eventId == null) {
            extendHoldsExpiry(routing, request);
            return;
        }
        UUID rowId = delegate.appendExtend(routing, request, eventId);
        LOGGER.info("[MOCK] Requesting hold expiry extension: aggregateId={}, orderId={}, newExpiresAt={}, eventId={}",
                routing.aggregateId(), request.orderId(), request.newExpiresAt(), rowId);
        loopbackDispatcher.afterCommit(() -> deliverExtendReply(rowId, routing, request));
    }

    /**
     * Runs on the loopback executor, strictly after commit: marks the
     * command row processed, then routes {@code HOLDS_EXPIRY_EXTENDED} or the
     * matching {@code HOLD_REJECTED} through
     * {@link AccountingHoldEventHandler} (US-9477 T01 / Task-9551).
     *
     * @param rowId identifier of the extend-command outbox row just committed
     * @param routing routing context
     * @param request the original extend request
     */
    private void deliverExtendReply(UUID rowId, SagaRouting routing, HoldExpiryExtendRequestDto request) {
        markProcessed(rowId);
        String correlationId = rowId.toString();
        Instant now = clock.instant();

        if (request == null
                || !isCanonicalUuid(request.orderId())
                || request.courseId() == null
                || request.courseId().isBlank()
                || request.newExpiresAt() == null) {
            LOGGER.warn("[MOCK] Malformed hold expiry extend command for aggregateId={}", routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, MALFORMED_COMMAND_CODE,
                            "[MOCK] malformed command", null)));
            return;
        }

        if (request.newExpiresAt().isBefore(now)) {
            LOGGER.warn("[MOCK] Hold expiry extend rejected, new_expires_at is in the past: aggregateId={}",
                    routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, INVALID_TTL_CODE,
                            "[MOCK] new_expires_at already passed", null)));
            return;
        }

        long maxSeconds = balances.getConfig().getMaxHoldExpiryExtensionSeconds();
        if (request.newExpiresAt().isAfter(now.plusSeconds(maxSeconds))) {
            LOGGER.warn("[MOCK] Hold expiry extend rejected, exceeds max ttl: aggregateId={}",
                    routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, INVALID_TTL_CODE,
                            "[MOCK] new_expires_at exceeds max ttl limit", null)));
            return;
        }

        MockBankBalances.ExtendResult result = balances.extendHolds(request.orderId(), request.newExpiresAt(), now);
        if (result.shortened()) {
            LOGGER.warn("[MOCK] Hold expiry extend rejected, shortens existing hold: aggregateId={}",
                    routing.aggregateId());
            accountingHoldEventHandler.handle(envelope(routing.organizationId(), EVENT_TYPE_HOLD_REJECTED,
                    new HoldEventDto(correlationId, null, null, INVALID_TTL_CODE,
                            "[MOCK] new_expires_at shortens existing hold", null)));
            return;
        }

        LOGGER.info("[MOCK] Holds expiry extended: aggregateId={}, orderId={}, count={}",
                routing.aggregateId(), request.orderId(), result.extendedHoldIds().size());
        accountingHoldEventHandler.handleHoldsExpiryExtended(EventEnvelope.of(
                EVENT_TYPE_HOLDS_EXPIRY_EXTENDED, PRODUCER,
                new HoldsExpiryExtendedDto(correlationId, request.orderId(), result.extendedHoldIds()))
                .withOrganization(routing.organizationId()));
    }

    /**
     * Checks if a string conforms to the canonical 36-char UUID format.
     *
     * @param value candidate string
     * @return true if non-null and matching canonical UUID
     */
    private static boolean isCanonicalUuid(String value) {
        return value != null && CANONICAL_UUID.matcher(value).matches();
    }

    /**
     * Builds the mock hold id: one per order for a direct purchase, and one
     * per account and order otherwise, as Accounting allows a single hold per
     * account and {@code order_id} (US-9472 T06). The account is a name-based
     * UUID of the student and course, so the id never exceeds the 100
     * characters of the {@code hold_id} columns.
     *
     * @param request the hold request
     * @return the mock hold id
     */
    private static String holdIdOf(BankHoldRequestDto request) {
        if (DIRECT_PURCHASE_ORDER_TYPE.equals(request.orderType())) {
            return HOLD_ID_PREFIX + request.orderId();
        }
        UUID account = UUID.nameUUIDFromBytes((request.studentId() + ACCOUNT_SEPARATOR + request.courseId())
                .getBytes(StandardCharsets.UTF_8));
        return HOLD_ID_PREFIX + request.orderId() + HOLD_ID_SEPARATOR + account;
    }

    /**
     * Time to live of a granted hold: {@code ttl_seconds} when the order is
     * not a direct purchase and carries one, else the mock default, since
     * Accounting ignores it for direct purchases (US-9472 T06).
     *
     * @param request the hold request
     * @return the time to live, in seconds
     */
    private static long ttlOf(BankHoldRequestDto request) {
        if (DIRECT_PURCHASE_ORDER_TYPE.equals(request.orderType()) || request.ttlSeconds() == null) {
            return DEFAULT_TTL_SECONDS;
        }
        return request.ttlSeconds();
    }

    /**
     * Builds the synthetic reply envelope, mirroring the {@code [MOCK]}
     * producer counterparty a real Kafka consumer would see.
     *
     * @param organizationId owner of the request row
     * @param eventType the reply's {@code eventType}
     * @param payload the reply payload
     * @return the built envelope
     */
    private EventEnvelope<HoldEventDto> envelope(UUID organizationId, String eventType, HoldEventDto payload) {
        return EventEnvelope.of(eventType, PRODUCER, payload).withOrganization(organizationId);
    }

    /**
     * Marks the command outbox row processed, in its own short transaction.
     *
     * @param rowId identifier of the row to mark
     */
    private void markProcessed(UUID rowId) {
        transactionTemplate.executeWithoutResult(status ->
                outboxEventRepository.findById(rowId).ifPresent(row -> {
                    row.setProcessed(true);
                    row.setProcessedAt(Instant.now(clock));
                    outboxEventRepository.save(row);
                }));
    }

    /**
     * {@inheritDoc}
     *
     * <p>Writes the same outbox row, then, after commit, marks it processed
     * and answers like Accounting (US-9474 T02): when every expected hold is
     * pending and they add up to the expected total, charges them all and
     * answers {@code COLLECTIVE_PURCHASE_CONFIRMED}; otherwise charges nobody
     * and answers {@code COLLECTIVE_PURCHASE_REJECTED} with
     * {@code HOLD_SET_MISMATCH}. An order or course id containing
     * {@code reject} is rejected with {@code STUDENT_UNENROLLED} (US-9475).</p>
     */
    @Override
    public void confirmCollectivePurchase(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request) {
        confirmCollectivePurchase(routing, request, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmCollectivePurchase(SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request,
                                          UUID eventId) {
        UUID rowId = eventId != null
                ? delegate.appendCollectiveConfirm(routing, request, eventId)
                : delegate.appendCollectiveConfirm(routing, request);
        LOGGER.info("[MOCK] Collective charge requested: goalId={}, orderId={}, holds={}, total={}, settlement={}",
                routing.aggregateId(), request.orderId(), request.expectedHoldIds().size(),
                request.expectedTotalAmount(), request.settlement());
        loopbackDispatcher.afterCommit(() -> deliverCollectiveReply(rowId, routing, request));
    }

    /**
     * Pauses the loopback evaluation of collective charge replies until the
     * gate is opened.
     *
     * @param gate gate to wait on
     */
    public static void holdBackCollectiveDelivery(CountDownLatch gate) {
        COLLECTIVE_DELIVERY_GATE.set(gate);
    }

    /**
     * Clears any active gate on collective reply evaluation.
     */
    public static void clearCollectiveDeliveryGate() {
        COLLECTIVE_DELIVERY_GATE.set(new CountDownLatch(0));
    }

    /**
     * Runs on the loopback executor, strictly after commit: marks the
     * command row processed, then routes the synthetic answer through
     * {@link AccountingCollectivePurchaseEventHandler#handle}.
     *
     * @param rowId identifier of the collective charge row just committed
     * @param routing routing context
     * @param request the original collective charge request
     */
    private void deliverCollectiveReply(UUID rowId, SagaRouting routing, BankCollectivePurchaseConfirmRequestDto request) {
        markProcessed(rowId);
        if (collectivePurchaseEventHandler == null) {
            return;
        }
        CountDownLatch gate = COLLECTIVE_DELIVERY_GATE.get();
        if (gate != null) {
            try {
                gate.await(COLLECTIVE_DELIVERY_GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        String reason = rejectionOf(request);
        String eventType = reason == null ? AccountingCollectivePurchaseEventHandler.EVENT_TYPE_CONFIRMED
                : AccountingCollectivePurchaseEventHandler.EVENT_TYPE_REJECTED;
        LOGGER.info("[MOCK] Collective charge answered: orderId={}, eventType={}, reason={}",
                request.orderId(), eventType, reason);
        collectivePurchaseEventHandler.handle(EventEnvelope.of(eventType, PRODUCER, new CollectivePurchaseEventDto(
                rowId.toString(), request.orderId(), request.courseId(), reason,
                reason == null ? null : "[MOCK] collective charge rejected",
                reason == null ? request.expectedTotalAmount() : null,
                reason == null ? request.expectedHoldIds() : null)).withOrganization(routing.organizationId()));
    }

    /**
     * Decides the mock's answer: the sentinel's code, or charges every
     * expected hold when they are all pending and add up to the total.
     *
     * @param request the collective charge request
     * @return the rejection code, or {@code null} when every hold was charged
     */
    private String rejectionOf(BankCollectivePurchaseConfirmRequestDto request) {
        if (isRejectSentinel(request)) {
            return STUDENT_UNENROLLED_CODE;
        }
        if (balances.confirmAll(request.expectedHoldIds(), request.expectedTotalAmount())) {
            return null;
        }
        return HOLD_SET_MISMATCH_CODE;
    }

    /**
     * Tells whether the request carries the {@code reject} sentinel in its
     * order or course id (US-9475 T03).
     *
     * @param request the collective charge request
     * @return {@code true} when the charge must be rejected
     */
    private static boolean isRejectSentinel(BankCollectivePurchaseConfirmRequestDto request) {
        return request.orderId().contains("reject")
                || request.courseId() != null && request.courseId().contains("reject");
    }
}

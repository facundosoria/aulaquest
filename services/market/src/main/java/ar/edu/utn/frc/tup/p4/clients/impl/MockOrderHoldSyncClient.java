package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mock implementation of {@link OrderHoldSyncClient} for local runs and tests.
 * Simulates Accounting's synchronous coin hold endpoints, mirroring
 * {@link MockBankHoldClient}'s behavior (sentinels, in-memory balances,
 * idempotency replay and rejection reasons).
 */
@SuppressWarnings("PMD.CommentSize")
public class MockOrderHoldSyncClient implements OrderHoldSyncClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockOrderHoldSyncClient.class);

    /**
     * Default time to live in seconds for a mock-granted hold.
     */
    private static final long DEFAULT_TTL_SECONDS = 300L;

    /**
     * Direct purchase order type accepted by Accounting.
     */
    private static final String DIRECT_PURCHASE_ORDER_TYPE = "DIRECT_PURCHASE";

    /**
     * Accounting error code for insufficient balance.
     */
    private static final String REASON_INSUFFICIENT_BALANCE = "INSUFFICIENT_BALANCE";

    /**
     * Accounting error code for missing account.
     */
    private static final String REASON_ACCOUNT_NOT_FOUND = "ACCOUNT_NOT_FOUND";

    /**
     * Accounting error code for missing hold.
     */
    private static final String REASON_HOLD_NOT_FOUND = "HOLD_NOT_FOUND";

    /**
     * Accounting error code for invalid hold state on confirm.
     */
    private static final String REASON_INVALID_HOLD_STATE = "INVALID_HOLD_STATE";

    /**
     * Accounting error code for invalid order type.
     */
    private static final String REASON_INVALID_ORDER_TYPE = "INVALID_ORDER_TYPE";

    /**
     * Accounting error code for non-positive or invalid amount.
     */
    private static final String REASON_INVALID_AMOUNT = "INVALID_AMOUNT";

    /**
     * Rejection code returned for unrecognized sentinel.
     */
    private static final String REASON_ACCOUNT_FROZEN = "ACCOUNT_FROZEN";

    /**
     * Student ID reserved for simulating an insufficient-funds rejection.
     */
    public static final String INSUFFICIENT_FUNDS_STUDENT_ID = "00000000-0000-4000-a000-000000000011";

    /**
     * Student ID reserved for simulating an unrecognized rejection code.
     */
    public static final String UNKNOWN_REJECTION_STUDENT_ID = "00000000-0000-4000-a000-000000000012";

    /**
     * Student ID reserved for simulating a Banco timeout/unavailability.
     */
    public static final String BANK_TIMEOUT_STUDENT_ID = "00000000-0000-4000-a000-000000000013";

    /**
     * Student ID reserved for simulating a Banco confirm timeout/unavailability.
     */
    public static final String CONFIRM_UNAVAILABLE_STUDENT_ID = "00000000-0000-4000-a000-000000000014";

    /**
     * Student ID reserved for simulating a Banco confirm failure.
     */
    public static final String CONFIRM_FAILED_STUDENT_ID = "00000000-0000-4000-a000-000000000015";

    /**
     * Student ID without an Accounting account.
     */
    public static final String NO_ACCOUNT_STUDENT_ID = "00000000-0000-4000-a000-000000000003";

    /**
     * Hold ID reserved for simulating confirm unavailability.
     */
    public static final UUID CONFIRM_UNAVAILABLE_HOLD_ID = UUID.fromString("00000000-0000-4000-a000-000000000014");

    /**
     * Hold ID reserved for simulating confirm failure.
     */
    public static final UUID CONFIRM_FAILED_HOLD_ID = UUID.fromString("00000000-0000-4000-a000-000000000015");

    /**
     * In-memory balances collaborator (optional).
     */
    private final MockBankBalances balances;

    /**
     * In-memory recorded create results for idempotency replay, keyed by orderId.
     */
    private final Map<UUID, OrderHoldResult> recordedCreates = new ConcurrentHashMap<>();

    /**
     * In-memory recorded confirm results for idempotency replay, keyed by holdId.
     */
    private final Map<UUID, OrderHoldResult> recordedConfirms = new ConcurrentHashMap<>();

    /**
     * Held amounts, keyed by holdId.
     */
    private final Map<UUID, BigDecimal> holdAmounts = new ConcurrentHashMap<>();

    /**
     * Student ID associated with each holdId.
     */
    private final Map<UUID, String> holdStudents = new ConcurrentHashMap<>();

    /**
     * Creates the mock client with optional {@link MockBankBalances}.
     *
     * @param bankBalances in-memory coin balances collaborator, may be null
     */
    public MockOrderHoldSyncClient(MockBankBalances bankBalances) {
        this.balances = bankBalances;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public OrderHoldResult createHold(OrderHoldCreateRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(request.orderId(), "orderId must not be null");

        OrderHoldResult existing = recordedCreates.get(request.orderId());
        if (existing != null) {
            LOGGER.info("[MOCK] Replaying synchronous order hold creation: orderId={}", request.orderId());
            return existing;
        }

        OrderHoldResult sentinelResult = checkSentinels(request);
        if (sentinelResult != null) {
            return sentinelResult;
        }

        OrderHoldResult validationResult = validateCreateRequest(request);
        if (validationResult != null) {
            return validationResult;
        }

        UUID holdId = UUID.nameUUIDFromBytes(("order-hold:" + request.orderId()).getBytes(StandardCharsets.UTF_8));
        Instant expiresAt = Instant.now().plusSeconds(DEFAULT_TTL_SECONDS);

        if (balances != null) {
            boolean reserved = balances.tryReserve(
                    holdId.toString(),
                    request.studentId(),
                    request.courseId(),
                    request.amount(),
                    request.orderId().toString(),
                    expiresAt,
                    request.orderType() != null ? request.orderType() : DIRECT_PURCHASE_ORDER_TYPE,
                    request.organizationId()
            );
            if (!reserved) {
                LOGGER.warn("[MOCK] In-memory balance insufficient for studentId={}, amount={}",
                        request.studentId(), request.amount());
                return recordCreate(request.orderId(),
                        new OrderHoldResult.Rejected(REASON_INSUFFICIENT_BALANCE, "[MOCK] insufficient balance"));
            }
        }

        holdAmounts.put(holdId, request.amount());
        if (request.studentId() != null) {
            holdStudents.put(holdId, request.studentId());
        }

        LOGGER.info("[MOCK] Order hold created: orderId={}, holdId={}, amount={}",
                request.orderId(), holdId, request.amount());
        return recordCreate(request.orderId(), new OrderHoldResult.Granted(holdId, expiresAt, request.amount()));
    }

    private OrderHoldResult checkSentinels(OrderHoldCreateRequest request) {
        String studentId = request.studentId();
        if (BANK_TIMEOUT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Simulating bank timeout for studentId={}, orderId={}", studentId, request.orderId());
            if (request.orderId() != null && request.amount() != null) {
                UUID holdId = UUID.nameUUIDFromBytes(("order-hold:" + request.orderId()).getBytes(StandardCharsets.UTF_8));
                holdAmounts.put(holdId, request.amount());
                holdStudents.put(holdId, studentId);
                if (balances != null) {
                    Instant expiresAt = Instant.now().plusSeconds(DEFAULT_TTL_SECONDS);
                    balances.tryReserve(
                            holdId.toString(),
                            request.studentId(),
                            request.courseId(),
                            request.amount(),
                            request.orderId().toString(),
                            expiresAt,
                            request.orderType() != null ? request.orderType() : DIRECT_PURCHASE_ORDER_TYPE,
                            request.organizationId()
                    );
                }
            }
            return new OrderHoldResult.Unknown("[MOCK] Simulated bank timeout");
        }
        if (INSUFFICIENT_FUNDS_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Simulating insufficient funds for studentId={}, orderId={}", studentId, request.orderId());
            return recordCreate(request.orderId(),
                    new OrderHoldResult.Rejected(REASON_INSUFFICIENT_BALANCE, "[MOCK] insufficient funds"));
        }
        if (NO_ACCOUNT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Simulating account not found for studentId={}, orderId={}", studentId, request.orderId());
            return recordCreate(request.orderId(),
                    new OrderHoldResult.Rejected(REASON_ACCOUNT_NOT_FOUND, "[MOCK] account not found"));
        }
        if (UNKNOWN_REJECTION_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Simulating unknown rejection for studentId={}, orderId={}", studentId, request.orderId());
            return recordCreate(request.orderId(),
                    new OrderHoldResult.Rejected(REASON_ACCOUNT_FROZEN, "[MOCK] unrecognized rejection"));
        }
        return null;
    }

    private OrderHoldResult validateCreateRequest(OrderHoldCreateRequest request) {
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            LOGGER.warn("[MOCK] Invalid amount for orderId={}: amount={}", request.orderId(), request.amount());
            return recordCreate(request.orderId(),
                    new OrderHoldResult.Rejected(REASON_INVALID_AMOUNT, "[MOCK] amount must be greater than zero"));
        }
        if (request.orderType() != null && !DIRECT_PURCHASE_ORDER_TYPE.equals(request.orderType())) {
            LOGGER.warn("[MOCK] Invalid orderType for orderId={}: orderType={}", request.orderId(), request.orderType());
            return recordCreate(request.orderId(),
                    new OrderHoldResult.Rejected(REASON_INVALID_ORDER_TYPE,
                            "[MOCK] only DIRECT_PURCHASE is accepted over HTTP"));
        }
        return null;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public OrderHoldResult confirmHold(OrderHoldConfirmRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(request.holdId(), "holdId must not be null");

        OrderHoldResult existing = recordedConfirms.get(request.holdId());
        if (existing != null) {
            LOGGER.info("[MOCK] Replaying synchronous order hold confirmation: holdId={}", request.holdId());
            return existing;
        }

        String studentId = holdStudents.get(request.holdId());
        if (CONFIRM_UNAVAILABLE_HOLD_ID.equals(request.holdId())
                || CONFIRM_UNAVAILABLE_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Simulating confirm timeout for holdId={}", request.holdId());
            return new OrderHoldResult.Unknown("[MOCK] confirm unavailable");
        }
        if (CONFIRM_FAILED_HOLD_ID.equals(request.holdId())
                || CONFIRM_FAILED_STUDENT_ID.equalsIgnoreCase(studentId)) {
            LOGGER.warn("[MOCK] Simulating confirm failure for holdId={}", request.holdId());
            return recordConfirm(request.holdId(),
                    new OrderHoldResult.Rejected(REASON_INVALID_HOLD_STATE, "[MOCK] confirm failed"));
        }

        BigDecimal amount = holdAmounts.get(request.holdId());
        if (balances != null) {
            boolean knownInBalances = balances.amountOf(request.holdId().toString()).isPresent();
            if (amount == null && !knownInBalances) {
                LOGGER.warn("[MOCK] Hold not found for confirm: holdId={}", request.holdId());
                return recordConfirm(request.holdId(),
                        new OrderHoldResult.Rejected(REASON_HOLD_NOT_FOUND, "[MOCK] hold not found"));
            }
            balances.confirm(request.holdId().toString());
            amount = balances.amountOf(request.holdId().toString())
                    .orElse(amount != null ? amount : BigDecimal.ZERO);
        } else if (amount == null) {
            LOGGER.warn("[MOCK] Hold not found for confirm: holdId={}", request.holdId());
            return recordConfirm(request.holdId(),
                    new OrderHoldResult.Rejected(REASON_HOLD_NOT_FOUND, "[MOCK] hold not found"));
        }

        LOGGER.info("[MOCK] Order hold confirmed: holdId={}, amount={}", request.holdId(), amount);
        return recordConfirm(request.holdId(), new OrderHoldResult.Confirmed(request.holdId(), amount));
    }

    private OrderHoldResult recordCreate(UUID orderId, OrderHoldResult result) {
        recordedCreates.put(orderId, result);
        return result;
    }

    private OrderHoldResult recordConfirm(UUID holdId, OrderHoldResult result) {
        recordedConfirms.put(holdId, result);
        return result;
    }
}

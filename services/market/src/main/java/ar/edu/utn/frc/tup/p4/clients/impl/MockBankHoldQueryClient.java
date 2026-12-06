package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import lombok.NoArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Mock client simulating Banco's hold-status query endpoint
 * ({@code GET /api/accounting/holds/{holdId}}), not registered in the
 * platform registry today. Mirrors {@link MockBankHoldClient}: selects
 * behavior by {@code holdId} sentinel, is {@code @Primary}, and logs with a
 * {@code [MOCK]} prefix (HD1). Registered only under the {@code mock}
 * transport. The Kafka transport uses {@link HttpBankHoldQueryClient}.
 */
@Component
@Primary
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
@NoArgsConstructor
public class MockBankHoldQueryClient implements BankHoldQueryClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockBankHoldQueryClient.class);

    /**
     * Prefix shared by every mock-generated {@code holdId}, mirroring
     * {@link MockBankHoldClient}'s scheme.
     */
    private static final String HOLD_ID_PREFIX = "hld-mock-";

    /**
     * Hold ID reserved for simulating a {@link BankHoldStatus#PENDING}
     * answer in tests. Also the default outcome for any other
     * {@code holdId}.
     */
    public static final String PENDING_HOLD_ID = "hld-mock-pending";

    /**
     * Hold ID reserved for simulating a {@link BankHoldStatus#COMMITTED}
     * answer in tests.
     */
    public static final String COMMITTED_HOLD_ID = "hld-mock-committed";

    /**
     * Hold ID reserved for simulating a {@link BankHoldStatus#RELEASED}
     * answer, with {@link #RELEASED_REASON}, in tests.
     */
    public static final String RELEASED_HOLD_ID = "hld-mock-released";

    /**
     * Hold ID reserved for simulating an expired hold in tests: Banco has no
     * separate expired status, so this is a {@link BankHoldStatus#RELEASED}
     * answer with {@link #TTL_EXPIRED_REASON} and an {@code expiresAt} in
     * the past.
     */
    public static final String EXPIRED_RELEASED_HOLD_ID = "hld-mock-expired";

    /**
     * Hold ID reserved for simulating a {@link BankHoldNotFoundException}
     * in tests.
     */
    public static final String NOT_FOUND_HOLD_ID = "hld-mock-not-found";

    /**
     * Hold ID reserved for simulating a {@link BankHoldUnavailableException}
     * in tests.
     */
    public static final String QUERY_UNAVAILABLE_HOLD_ID = "hld-mock-query-unavailable";

    /**
     * Hold ID reserved for simulating an unrecognized Banco wire status,
     * resolving to {@link BankHoldStatus#UNKNOWN}, in tests.
     */
    public static final String UNKNOWN_STATUS_HOLD_ID = "hld-mock-unknown-status";

    /**
     * Raw Banco wire status code used by {@link #UNKNOWN_STATUS_HOLD_ID},
     * which does not match any canonical {@link BankHoldStatus} value.
     */
    private static final String UNKNOWN_STATUS_RAW_CODE = "FROZEN";

    /**
     * Order ID reserved for simulating a {@link BankHoldStatus#PENDING}
     * answer in tests. Also the default outcome for any other {@code orderId}.
     */
    public static final String PENDING_ORDER_ID = "ord-mock-pending";

    /**
     * Order ID reserved for simulating a {@link BankHoldStatus#COMMITTED}
     * answer in tests.
     */
    public static final String COMMITTED_ORDER_ID = "ord-mock-committed";

    /**
     * Order ID reserved for simulating a {@link BankHoldStatus#RELEASED}
     * answer, with {@link #RELEASED_REASON}, in tests.
     */
    public static final String RELEASED_ORDER_ID = "ord-mock-released";

    /**
     * Order ID reserved for simulating an expired hold in tests.
     */
    public static final String EXPIRED_ORDER_ID = "ord-mock-expired";

    /**
     * Order ID reserved for simulating a {@link BankHoldNotFoundException}
     * in tests.
     */
    public static final String NOT_FOUND_ORDER_ID = "ord-mock-not-found";

    /**
     * Order ID reserved for simulating a {@link BankHoldUnavailableException}
     * in tests.
     */
    public static final String QUERY_UNAVAILABLE_ORDER_ID = "ord-mock-query-unavailable";

    /**
     * Order ID reserved for simulating an unrecognized Banco wire status,
     * resolving to {@link BankHoldStatus#UNKNOWN}, in tests.
     */
    public static final String UNKNOWN_STATUS_ORDER_ID = "ord-mock-unknown-status";

    /**
     * Release reason returned for {@link #RELEASED_HOLD_ID}.
     */
    public static final String RELEASED_REASON = "ITEM_PROVISION_FAILED";

    /**
     * Release reason returned for {@link #EXPIRED_RELEASED_HOLD_ID}.
     */
    public static final String TTL_EXPIRED_REASON = "TTL_EXPIRED";

    /**
     * Mock amount returned for every hold status query.
     */
    public static final BigDecimal MOCK_AMOUNT = new BigDecimal("350.00");

    /**
     * Mock order type returned for every hold status query.
     */
    public static final String MOCK_ORDER_TYPE = "DIRECT_PURCHASE";

    /**
     * Time-to-live, in seconds, added to {@code now} for a non-expired
     * hold's {@code expiresAt}.
     */
    private static final long DEFAULT_TTL_SECONDS = 300L;

    /**
     * Seconds subtracted from {@code now} for
     * {@link #EXPIRED_RELEASED_HOLD_ID}'s {@code expiresAt}.
     */
    private static final long EXPIRED_OFFSET_SECONDS = 60L;

    /**
     * {@inheritDoc}
     */
    @Override
    public BankHoldStatusResponseDto getHoldStatus(String holdId, UUID organizationId) {
        if (holdId == null || holdId.isBlank()) {
            throw new IllegalArgumentException("holdId must not be null or blank");
        }
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        LOGGER.info("[MOCK] Querying hold status: holdId={}", holdId);

        if (NOT_FOUND_HOLD_ID.equalsIgnoreCase(holdId)) {
            LOGGER.warn("[MOCK] Hold not found simulated for holdId={}", holdId);
            throw new BankHoldNotFoundException("No hold found for holdId=" + holdId);
        }

        if (QUERY_UNAVAILABLE_HOLD_ID.equalsIgnoreCase(holdId)) {
            LOGGER.warn("[MOCK] Query unavailability simulated for holdId={}", holdId);
            throw new BankHoldUnavailableException();
        }

        if (RELEASED_HOLD_ID.equalsIgnoreCase(holdId)) {
            return response(holdId, BankHoldStatus.RELEASED, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS),
                    RELEASED_REASON);
        }

        if (EXPIRED_RELEASED_HOLD_ID.equalsIgnoreCase(holdId)) {
            return response(holdId, BankHoldStatus.RELEASED, Instant.now().minusSeconds(EXPIRED_OFFSET_SECONDS),
                    TTL_EXPIRED_REASON);
        }

        if (COMMITTED_HOLD_ID.equalsIgnoreCase(holdId)) {
            return response(holdId, BankHoldStatus.COMMITTED, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), null);
        }

        if (UNKNOWN_STATUS_HOLD_ID.equalsIgnoreCase(holdId)) {
            BankHoldStatus status = resolveStatus(UNKNOWN_STATUS_RAW_CODE, holdId);
            return response(holdId, status, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), null);
        }

        return response(holdId, BankHoldStatus.PENDING, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public BankHoldStatusResponseDto getHoldByOrder(String courseId, String studentId,
                                                    String orderId, UUID organizationId) {
        validateOrderParams(courseId, studentId, orderId, organizationId);
        LOGGER.info("[MOCK] Querying hold for order: courseId={}, studentId={}, orderId={}",
                courseId, studentId, orderId);

        if (isSentinel(orderId, NOT_FOUND_ORDER_ID, NOT_FOUND_HOLD_ID)) {
            LOGGER.warn("[MOCK] Hold not found simulated for orderId={}", orderId);
            throw new BankHoldNotFoundException("No hold found for orderId=" + orderId);
        }

        if (isSentinel(orderId, QUERY_UNAVAILABLE_ORDER_ID, QUERY_UNAVAILABLE_HOLD_ID)) {
            LOGGER.warn("[MOCK] Query unavailability simulated for orderId={}", orderId);
            throw new BankHoldUnavailableException();
        }

        String holdId;
        try {
            UUID.fromString(orderId);
            holdId = UUID.nameUUIDFromBytes(("order-hold:" + orderId).getBytes(StandardCharsets.UTF_8)).toString();
        } catch (IllegalArgumentException ex) {
            holdId = HOLD_ID_PREFIX + orderId;
        }
        return simulateOrderResponse(holdId, orderId);
    }

    private void validateOrderParams(String courseId, String studentId,
                                     String orderId, UUID organizationId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("courseId must not be null or blank");
        }
        if (studentId == null || studentId.isBlank()) {
            throw new IllegalArgumentException("studentId must not be null or blank");
        }
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("orderId must not be null or blank");
        }
        Objects.requireNonNull(organizationId, "organizationId must not be null");
    }

    private static boolean isSentinel(String value, String sentinel1, String sentinel2) {
        return sentinel1.equalsIgnoreCase(value) || sentinel2.equalsIgnoreCase(value);
    }

    private BankHoldStatusResponseDto simulateOrderResponse(String holdId, String orderId) {
        if (isSentinel(orderId, RELEASED_ORDER_ID, RELEASED_HOLD_ID)) {
            return new BankHoldStatusResponseDto(holdId, orderId, MOCK_ORDER_TYPE, MOCK_AMOUNT,
                    BankHoldStatus.RELEASED, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), RELEASED_REASON);
        }
        if (isSentinel(orderId, EXPIRED_ORDER_ID, EXPIRED_RELEASED_HOLD_ID)) {
            return new BankHoldStatusResponseDto(holdId, orderId, MOCK_ORDER_TYPE, MOCK_AMOUNT,
                    BankHoldStatus.RELEASED, Instant.now().minusSeconds(EXPIRED_OFFSET_SECONDS), TTL_EXPIRED_REASON);
        }
        if (isSentinel(orderId, COMMITTED_ORDER_ID, COMMITTED_HOLD_ID)) {
            return new BankHoldStatusResponseDto(holdId, orderId, MOCK_ORDER_TYPE, MOCK_AMOUNT,
                    BankHoldStatus.COMMITTED, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), null);
        }
        if (isSentinel(orderId, UNKNOWN_STATUS_ORDER_ID, UNKNOWN_STATUS_HOLD_ID)) {
            BankHoldStatus status = resolveStatus(UNKNOWN_STATUS_RAW_CODE, orderId);
            return new BankHoldStatusResponseDto(holdId, orderId, MOCK_ORDER_TYPE, MOCK_AMOUNT,
                    status, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), null);
        }
        return new BankHoldStatusResponseDto(holdId, orderId, MOCK_ORDER_TYPE, MOCK_AMOUNT,
                BankHoldStatus.PENDING, Instant.now().plusSeconds(DEFAULT_TTL_SECONDS), null);
    }

    /**
     * Resolves the raw Banco wire status code into a typed
     * {@link BankHoldStatus}, logging exactly one {@code WARN} when the
     * resolution falls back to {@link BankHoldStatus#UNKNOWN}.
     *
     * @param rawCode raw Banco wire status code
     * @param holdId hold identifier the status was queried for, used only
     *               for the warning log
     * @return the resolved status
     */
    private BankHoldStatus resolveStatus(String rawCode, String holdId) {
        BankHoldStatus status = BankHoldStatus.fromWireCode(rawCode);
        if (status == BankHoldStatus.UNKNOWN) {
            LOGGER.warn("[MOCK] Unrecognized Banco hold status: holdId={}, rawStatus={}", holdId, rawCode);
        }
        return status;
    }

    /**
     * Builds the response DTO shared by every sentinel that does not throw,
     * deriving {@code orderId} by stripping the {@link #HOLD_ID_PREFIX}.
     *
     * @param holdId hold identifier queried
     * @param status resolved status
     * @param expiresAt hold expiration instant
     * @param releaseReason release reason, or {@code null} when not applicable
     * @return the built response DTO
     */
    private BankHoldStatusResponseDto response(String holdId, BankHoldStatus status, Instant expiresAt,
            String releaseReason) {
        String orderId = holdId.toLowerCase(java.util.Locale.ROOT).startsWith(HOLD_ID_PREFIX)
                ? holdId.substring(HOLD_ID_PREFIX.length())
                : holdId;
        return new BankHoldStatusResponseDto(holdId, orderId, MOCK_ORDER_TYPE, MOCK_AMOUNT, status, expiresAt,
                releaseReason);
    }
}

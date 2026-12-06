package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmDeliveryBlockDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureConstants;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import lombok.NoArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory mock implementation of {@link LlmCreditMarketClient}.
 * Active when {@code market.ai-credits.client=mock} (the default).
 */
@Component
@NoArgsConstructor
@ConditionalOnProperty(name = "market.ai-credits.client", havingValue = "mock", matchIfMissing = true)
public class MockLlmCreditMarketClient implements LlmCreditMarketClient {

    /**
     * Default capacity allocated per offer reference: 1,000,000 credits.
     */
    public static final long DEFAULT_POOL_CAPACITY = 1_000_000L;

    /**
     * Contract version string.
     */
    public static final String CONTRACT_VERSION = "b8-candidate-1";

    /**
     * Credits policy string.
     */
    public static final String CREDITS_POLICY = "CREDITS_V1";

    /** HTTP 404 Not Found. */
    private static final int HTTP_NOT_FOUND = 404;

    /** HTTP 409 Conflict. */
    private static final int HTTP_CONFLICT = 409;

    /** Validation message for organizationId. */
    private static final String ORG_ID_NOT_NULL = "organizationId must not be null";

    /** Validation message for cohortId. */
    private static final String COHORT_ID_NOT_NULL = "cohortId must not be null";

    /** Validation message for llmOrderId. */
    private static final String LLM_ORDER_ID_NOT_NULL = "llmOrderId must not be null";

    /** Validation message for capacityPoolId. */
    private static final String POOL_ID_NOT_NULL = "capacityPoolId must not be null";

    /** Validation message for reservationId. */
    private static final String RESERVATION_ID_NOT_NULL = "reservationId must not be null";

    /** Status DELIVERED. */
    private static final String STATUS_DELIVERED = "DELIVERED";

    /** Status CANCELLED. */
    private static final String STATUS_CANCELLED = "CANCELLED";

    /** Status RESERVED. */
    private static final String STATUS_RESERVED = "RESERVED";

    /** Status REJECTED. */
    private static final String STATUS_REJECTED = "REJECTED";

    /** Status NOT_REQUESTED. */
    private static final String STATUS_NOT_REQUESTED = "NOT_REQUESTED";

    /** State OPEN. */
    private static final String STATE_OPEN = "OPEN";

    /** State CLOSING. */
    private static final String STATE_CLOSING = "CLOSING";

    /** State CLOSED. */
    private static final String STATE_CLOSED = "CLOSED";

    /**
     * Pools indexed by offer reference.
     */
    private final Map<String, MockPoolState> poolsByOffer = new ConcurrentHashMap<>();

    /**
     * Pools indexed by capacity pool ID.
     */
    private final Map<UUID, MockPoolState> poolsById = new ConcurrentHashMap<>();

    /**
     * Orders indexed by LLM order ID.
     */
    private final Map<UUID, LlmOrderDto> orders = new ConcurrentHashMap<>();

    /**
     * Reservation requests stored for idempotency checking.
     */
    private final Map<UUID, LlmReserveRequestDto> reservationRequests = new ConcurrentHashMap<>();

    /**
     * Closures indexed by LLM order ID for idempotency.
     */
    private final Map<UUID, LlmOrderClosureResponseDto> closures = new ConcurrentHashMap<>();

    /**
     * Clears all in-memory state.
     */
    public void reset() {
        poolsByOffer.clear();
        poolsById.clear();
        orders.clear();
        reservationRequests.clear();
        closures.clear();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmPoolDto linkPool(UUID organizationId, String cohortId, String offerRef, int creditsQuantity) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(offerRef, "offerRef must not be null");

        MockPoolState pool = poolsByOffer.computeIfAbsent(offerRef, ref -> {
            UUID id = UUID.nameUUIDFromBytes(ref.getBytes(StandardCharsets.UTF_8));
            MockPoolState state = new MockPoolState(id, creditsQuantity);
            poolsById.put(id, state);
            return state;
        });

        synchronized (pool) {
            pool.packageCredits = creditsQuantity;
            return pool.toDto();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmPoolDto getPool(UUID organizationId, String cohortId, UUID capacityPoolId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(capacityPoolId, POOL_ID_NOT_NULL);

        MockPoolState pool = poolsById.get(capacityPoolId);
        if (pool == null) {
            throw new LlmCreditMarketException("Capacity pool not found: " + capacityPoolId,
                    "capacity_pool_not_found", HTTP_NOT_FOUND, false, false);
        }
        synchronized (pool) {
            return pool.toDto();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderDto reserve(UUID llmOrderId, LlmReserveRequestDto request) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(request.organizationId(), ORG_ID_NOT_NULL);
        Objects.requireNonNull(request.capacityPoolId(), POOL_ID_NOT_NULL);

        LlmOrderDto existingOrder = orders.get(llmOrderId);
        if (existingOrder != null) {
            LlmReserveRequestDto existingReq = reservationRequests.get(llmOrderId);
            if (isSameReservationRequest(existingReq, request)) {
                return existingOrder;
            }
            throw new LlmCreditMarketException("Idempotency conflict for order: " + llmOrderId,
                    "idempotency_conflict", HTTP_CONFLICT, false, false);
        }

        MockPoolState pool = poolsById.get(request.capacityPoolId());
        if (pool == null) {
            throw new LlmCreditMarketException("Capacity pool not found: " + request.capacityPoolId(),
                    "capacity_pool_not_found", HTTP_NOT_FOUND, false, false);
        }

        synchronized (pool) {
            if (STATE_CLOSED.equals(pool.state) || STATE_CLOSING.equals(pool.state)) {
                throw new LlmCreditMarketException("Capacity pool closed: " + request.capacityPoolId(),
                        "capacity_pool_closed", HTTP_CONFLICT, false, false);
            }

            if (pool.availableCredits < request.creditsQuantity()) {
                LlmOrderDto rejected = new LlmOrderDto(
                        CONTRACT_VERSION,
                        llmOrderId,
                        null,
                        request.capacityPoolId(),
                        request.organizationId(),
                        request.cohortId(),
                        request.studentId(),
                        request.creditsQuantity(),
                        STATUS_REJECTED,
                        STATUS_NOT_REQUESTED,
                        "INSUFFICIENT_CAPACITY",
                        1L,
                        null
                );
                orders.put(llmOrderId, rejected);
                reservationRequests.put(llmOrderId, request);
                return rejected;
            }

            pool.availableCredits -= request.creditsQuantity();
            pool.reservedCredits += request.creditsQuantity();
            pool.version++;

            UUID reservationId = UUID.randomUUID();
            LlmOrderDto reserved = new LlmOrderDto(
                    CONTRACT_VERSION,
                    llmOrderId,
                    reservationId,
                    request.capacityPoolId(),
                    request.organizationId(),
                    request.cohortId(),
                    request.studentId(),
                    request.creditsQuantity(),
                    STATUS_RESERVED,
                    STATUS_NOT_REQUESTED,
                    null,
                    1L,
                    null
            );
            orders.put(llmOrderId, reserved);
            reservationRequests.put(llmOrderId, request);
            return reserved;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<LlmOrderDto> getOrder(UUID organizationId, String cohortId, UUID llmOrderId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);

        return Optional.ofNullable(orders.get(llmOrderId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderDto deliver(UUID organizationId, String cohortId, UUID llmOrderId, UUID reservationId,
                               String holdId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(reservationId, RESERVATION_ID_NOT_NULL);
        Objects.requireNonNull(holdId, "holdId must not be null");

        LlmOrderDto order = orders.get(llmOrderId);
        if (order == null) {
            throw new LlmCreditMarketException("Order not found: " + llmOrderId,
                    "order_not_found", HTTP_NOT_FOUND, false, false);
        }

        if (STATUS_DELIVERED.equals(order.reservationStatus())) {
            return order;
        }

        MockPoolState pool = poolsById.get(order.capacityPoolId());
        if (pool != null) {
            synchronized (pool) {
                pool.reservedCredits -= order.creditsQuantity();
                pool.deliveredCredits += order.creditsQuantity();
                pool.version++;
            }
        }

        LlmDeliveryBlockDto delivery = new LlmDeliveryBlockDto(
                order.creditsQuantity().longValue(),
                0L,
                0L,
                order.creditsQuantity().longValue(),
                false
        );

        LlmOrderDto delivered = new LlmOrderDto(
                order.contractVersion(),
                order.orderId(),
                order.reservationId(),
                order.capacityPoolId(),
                order.organizationId(),
                order.cohortId(),
                order.studentId(),
                order.creditsQuantity(),
                STATUS_DELIVERED,
                STATUS_DELIVERED,
                null,
                order.version() + 1,
                delivery
        );
        orders.put(llmOrderId, delivered);
        return delivered;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderDto cancel(UUID organizationId, String cohortId, UUID llmOrderId, UUID reservationId,
                              String holdId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(reservationId, RESERVATION_ID_NOT_NULL);

        LlmOrderDto order = orders.get(llmOrderId);
        if (order == null) {
            throw new LlmCreditMarketException("Order not found: " + llmOrderId,
                    "order_not_found", HTTP_NOT_FOUND, false, false);
        }

        if (STATUS_CANCELLED.equals(order.reservationStatus())) {
            return order;
        }

        if (STATUS_DELIVERED.equals(order.reservationStatus())) {
            throw new LlmCreditMarketException("Order already delivered: " + llmOrderId,
                    "already_delivered", HTTP_CONFLICT, false, false);
        }

        if (STATUS_RESERVED.equals(order.reservationStatus())) {
            MockPoolState pool = poolsById.get(order.capacityPoolId());
            if (pool != null) {
                synchronized (pool) {
                    pool.reservedCredits -= order.creditsQuantity();
                    pool.availableCredits += order.creditsQuantity();
                    pool.version++;
                }
            }
        }

        LlmOrderDto cancelled = new LlmOrderDto(
                order.contractVersion(),
                order.orderId(),
                order.reservationId(),
                order.capacityPoolId(),
                order.organizationId(),
                order.cohortId(),
                order.studentId(),
                order.creditsQuantity(),
                STATUS_CANCELLED,
                STATUS_NOT_REQUESTED,
                null,
                order.version() + 1,
                null
        );
        orders.put(llmOrderId, cancelled);
        return cancelled;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmPoolDto requestClosure(UUID organizationId, String cohortId, UUID capacityPoolId) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(cohortId, COHORT_ID_NOT_NULL);
        Objects.requireNonNull(capacityPoolId, POOL_ID_NOT_NULL);

        MockPoolState pool = poolsById.get(capacityPoolId);
        if (pool == null) {
            throw new LlmCreditMarketException("Capacity pool not found: " + capacityPoolId,
                    "capacity_pool_not_found", HTTP_NOT_FOUND, false, false);
        }

        synchronized (pool) {
            pool.releasedCredits = pool.availableCredits;
            pool.commitmentsPending = pool.reservedCredits;
            pool.availableCredits = 0L;
            pool.state = pool.reservedCredits > 0 ? STATE_CLOSING : STATE_CLOSED;
            pool.version++;
            return pool.toDto();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmOrderClosureResponseDto closeOrder(UUID organizationId, UUID llmOrderId,
                                                 LlmOrderClosureRequestDto request) {
        Objects.requireNonNull(organizationId, ORG_ID_NOT_NULL);
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_NOT_NULL);
        Objects.requireNonNull(request, "request must not be null");

        LlmOrderClosureResponseDto existingClosure = closures.get(llmOrderId);
        if (existingClosure != null) {
            return existingClosure;
        }

        LlmOrderDto order = orders.get(llmOrderId);
        if (order == null) {
            throw new LlmCreditMarketException("Order not found: " + llmOrderId,
                    "order_not_found", HTTP_NOT_FOUND, false, false);
        }

        if (STATUS_DELIVERED.equals(order.reservationStatus())) {
            throw new LlmCreditMarketException("Order already delivered: " + llmOrderId,
                    LlmOrderClosureConstants.CODE_ORDER_ALREADY_DELIVERED, HTTP_CONFLICT, false, false);
        }

        if (STATUS_RESERVED.equals(order.reservationStatus())) {
            MockPoolState pool = poolsById.get(order.capacityPoolId());
            if (pool != null) {
                synchronized (pool) {
                    pool.reservedCredits -= order.creditsQuantity();
                    pool.availableCredits += order.creditsQuantity();
                    pool.version++;
                }
            }
        }

        LlmOrderClosureResponseDto closure = new LlmOrderClosureResponseDto(
                llmOrderId,
                order.reservationId(),
                LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED,
                Instant.now()
        );
        closures.put(llmOrderId, closure);

        LlmOrderDto closedOrder = new LlmOrderDto(
                order.contractVersion(),
                order.orderId(),
                order.reservationId(),
                order.capacityPoolId(),
                order.organizationId(),
                order.cohortId(),
                order.studentId(),
                order.creditsQuantity(),
                LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED,
                STATUS_NOT_REQUESTED,
                null,
                order.version() + 1,
                null
        );
        orders.put(llmOrderId, closedOrder);

        return closure;
    }

    private static boolean isSameReservationRequest(LlmReserveRequestDto a, LlmReserveRequestDto b) {
        if (a == null || b == null) {
            return false;
        }
        return Objects.equals(a.organizationId(), b.organizationId())
                && Objects.equals(a.cohortId(), b.cohortId())
                && Objects.equals(a.offerId(), b.offerId())
                && Objects.equals(a.capacityPoolId(), b.capacityPoolId())
                && Objects.equals(a.studentId(), b.studentId())
                && a.creditsQuantity() == b.creditsQuantity();
    }

    /**
     * Internal mutable state holder for a capacity pool in memory.
     */
    private static final class MockPoolState {
        /**
         * Pool identifier.
         */
        private final UUID id;

        /**
         * Lifecycle state: OPEN, CLOSING, CLOSED.
         */
        private String state = STATE_OPEN;

        /**
         * State version.
         */
        private long version = 1L;

        /**
         * Available capacity.
         */
        private long availableCredits = DEFAULT_POOL_CAPACITY;

        /**
         * Reserved capacity.
         */
        private long reservedCredits;

        /**
         * Delivered capacity.
         */
        private long deliveredCredits;

        /**
         * Credits quantity per package.
         */
        private Integer packageCredits;

        /**
         * Released capacity on closure.
         */
        private Long releasedCredits;

        /**
         * Pending commitments on closure.
         */
        private Long commitmentsPending;

        MockPoolState(UUID poolId, int creditsPerPackage) {
            this.id = poolId;
            this.packageCredits = creditsPerPackage;
        }

        LlmPoolDto toDto() {
            Integer packagesAvailable = null;
            if (packageCredits != null && packageCredits > 0) {
                packagesAvailable = (int) (availableCredits / packageCredits);
            }
            return new LlmPoolDto(
                    CONTRACT_VERSION,
                    id,
                    state,
                    version,
                    CREDITS_POLICY,
                    DEFAULT_POOL_CAPACITY,
                    availableCredits,
                    reservedCredits,
                    0L,
                    deliveredCredits,
                    packageCredits,
                    packagesAvailable,
                    releasedCredits,
                    commitmentsPending
            );
        }
    }
}

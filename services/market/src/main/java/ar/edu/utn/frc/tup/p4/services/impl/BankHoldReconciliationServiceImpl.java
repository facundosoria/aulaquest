package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.BankHoldReconciliationService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implementation of {@link BankHoldReconciliationService} (change 4,
 * proposal §2, design Data Flow). Fetches exactly one keyset-paged page per
 * call from {@link OrderRepository#findLapsedGrantedHolds}, queries
 * {@link BankHoldQueryClient} for each candidate with no active transaction,
 * and calls the guarded {@link OrderHoldService#expireGrantedHold} (its own
 * short transaction) only on {@code RELEASED}/{@code EXPIRED}. Every
 * candidate's handling is wrapped in its own try/catch so one order's
 * failure — a client exception, or an optimistic-locking failure from
 * {@code expireGrantedHold}'s commit — never aborts the remaining
 * candidates in the same page (design Data Flow note, proposal §2).
 *
 * <p>An explicit constructor, not {@code @RequiredArgsConstructor}, because
 * {@link #batchSize} is a {@code @Value}-injected primitive rather than an
 * autowired collaborator (design File Changes row).</p>
 */
@Service
public class BankHoldReconciliationServiceImpl implements BankHoldReconciliationService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(BankHoldReconciliationServiceImpl.class);

    /**
     * Repository used to page through lapsed {@code HOLD_GRANTED} candidates.
     */
    private final OrderRepository orderRepository;

    /**
     * Client used to query Banco for a hold's current status, with no
     * active transaction (proposal §2).
     */
    private final BankHoldQueryClient bankHoldQueryClient;

    /**
     * Service applying the guarded {@code HOLD_GRANTED -> EXPIRED} transition
     * (its own short transaction) when Banco answers {@code RELEASED} or
     * {@code EXPIRED}.
     */
    private final OrderHoldService orderHoldService;

    /**
     * Application clock: {@code holdExpiresAt} is compared against its
     * instant in UTC, and {@code updatedAt} against its instant in the
     * clock's own zone (US-5219 T02).
     */
    private final Clock clock;

    /**
     * Maximum number of candidates fetched per scheduler tick (design
     * "Paging" decision).
     */
    private final int batchSize;

    /**
     * Fallback direct-purchase hold TTL in seconds, used only when a legacy
     * row has no {@code holdExpiresAt}.
     */
    private final long defaultHoldTtlSeconds;

    /**
     * Keyset paging cursor (design "Paging" decision): advances to the last
     * processed id on a full page, resets to {@code 0} on a short page so
     * the sweep round-robins the table instead of starving orders past the
     * first page.
     */
    private final AtomicLong cursor = new AtomicLong(0L);

    /**
     * Builds the service with its collaborators, the configured batch size,
     * and the configured legacy fallback hold TTL.
     *
     * @param repository repository used to page through candidates
     * @param queryClient client used to query Banco for a hold's status
     * @param holdService service applying the guarded expiry transition
     * @param applicationClock clock providing the current instant and the
     *     zone of {@code updatedAt}
     * @param configuredBatchSize maximum number of candidates fetched per tick
     * @param configuredDefaultTtlSeconds fallback hold TTL in seconds for
     *     legacy rows without {@code holdExpiresAt} ({@code > 0})
     * @throws IllegalStateException when {@code configuredDefaultTtlSeconds <= 0}
     */
    public BankHoldReconciliationServiceImpl(OrderRepository repository,
            BankHoldQueryClient queryClient, OrderHoldService holdService, Clock applicationClock,
            @Value("${bank-hold.reconciliation.batch-size:50}") int configuredBatchSize,
            @Value("${market.holds.direct-purchase.default-ttl-seconds:300}") long configuredDefaultTtlSeconds) {
        if (configuredDefaultTtlSeconds <= 0) {
            throw new IllegalStateException(
                    "market.holds.direct-purchase.default-ttl-seconds must be > 0, got "
                            + configuredDefaultTtlSeconds);
        }
        this.orderRepository = repository;
        this.bankHoldQueryClient = queryClient;
        this.orderHoldService = holdService;
        this.clock = applicationClock;
        this.batchSize = configuredBatchSize;
        this.defaultHoldTtlSeconds = configuredDefaultTtlSeconds;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Both query arguments come from a single clock instant. {@code now} is
     * that instant in UTC, the zone {@code holdExpiresAt} is stored in;
     * {@code legacyCutoff} is that instant in the clock's zone, the zone
     * {@code updatedAt} is written in, minus the fallback hold TTL.</p>
     */
    @Override
    public void reconcileLapsedGrantedHolds() {
        Instant instant = clock.instant();
        LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        LocalDateTime legacyCutoff = LocalDateTime.ofInstant(instant, clock.getZone())
                .minusSeconds(defaultHoldTtlSeconds);

        List<OrderEntity> page = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, legacyCutoff, cursor.get(), Limit.of(batchSize));

        for (OrderEntity order : page) {
            try {
                reconcileOne(order);
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping reconciliation for orderId={} after an unexpected failure: {}",
                        order.getId(), ex.getMessage());
            }
        }

        if (page.size() == batchSize) {
            cursor.set(page.get(page.size() - 1).getId());
        } else {
            cursor.set(0L);
        }
    }

    /**
     * Reconciles a single candidate: skips a null/blank {@code holdId} up
     * front (no Banco call), queries Banco for the hold's status, and acts
     * on the answer per the proposal's per-order decision table.
     *
     * @param order the candidate order, already selected by the repository query
     */
    private void reconcileOne(OrderEntity order) {
        String holdId = order.getHoldId();
        if (holdId == null || holdId.isBlank()) {
            LOGGER.error("Skipping reconciliation for orderId={}: holdId is null or blank", order.getId());
            return;
        }

        BankHoldStatusResponseDto response;
        try {
            response = bankHoldQueryClient.getHoldStatus(holdId, order.getOrganizationId());
        } catch (BankHoldNotFoundException ex) {
            LOGGER.error("Banco does not know holdId={} for orderId={}; flagged for manual review: {}",
                    holdId, order.getId(), ex.getMessage());
            return;
        } catch (RuntimeException ex) {
            LOGGER.warn("Banco query failed for orderId={}, holdId={}; retried next tick: {}",
                    order.getId(), holdId, ex.getMessage());
            return;
        }

        applyResponse(order, holdId, response);
    }

    /**
     * Acts on Banco's resolved hold status for one candidate (proposal §2
     * per-order decision table). A switch EXPRESSION (not statement),
     * exhaustive over all four {@code BankHoldStatus} constants with no
     * default clause by design: the compiler, not a fallback branch,
     * guarantees every outcome is classified. {@code RELEASED} also covers
     * an expired hold (Banco has no separate expired status; expiration is
     * {@code RELEASED} with {@code releaseReason = TTL_EXPIRED}).
     *
     * @param order the candidate order
     * @param holdId Banco-issued hold identifier
     * @param response Banco's resolved status response
     */
    private void applyResponse(OrderEntity order, String holdId, BankHoldStatusResponseDto response) {
        Runnable action = switch (response.status()) {
            case RELEASED -> () -> orderHoldService.expireGrantedHold(order.getId());
            case PENDING -> () -> LOGGER.debug("Hold still PENDING for orderId={}, holdId={}; retried next tick",
                    order.getId(), holdId);
            case COMMITTED -> () -> LOGGER.error(
                    "Hold COMMITTED while order is still HOLD_GRANTED; anomaly for manual review: "
                            + "orderId={}, holdId={}", order.getId(), holdId);
            case UNKNOWN -> () -> { /* no-op: the client already logged its own WARN */ };
        };
        action.run();
    }
}

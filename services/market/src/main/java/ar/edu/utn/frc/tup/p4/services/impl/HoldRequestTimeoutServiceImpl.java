package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.HoldRequestTimeoutService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implementation of {@link HoldRequestTimeoutService} (US-10510).
 * Fetches keyset-paged orders from
 * {@link OrderRepository#findTimedOutHoldRequests} outside any transaction.
 * With {@code purchase.hold-request-timeout.query-accounting=true}, queries
 * Accounting before expiring an order at {@code HOLD_REQUESTED}: an active
 * pending hold resumes the purchase flow via
 * {@link OrderHoldService#applyHoldGranted}. With the flag off (the default)
 * every timed-out order expires directly.
 */
@Service
public class HoldRequestTimeoutServiceImpl implements HoldRequestTimeoutService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(HoldRequestTimeoutServiceImpl.class);

    /**
     * Repository used to page through timed-out orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Service applying the guarded hold result and expiry transitions.
     */
    private final OrderHoldService orderHoldService;

    /**
     * Client querying Accounting for the hold of an order.
     */
    private final BankHoldQueryClient bankHoldQueryClient;

    /**
     * Application clock providing the current instant and zone.
     */
    private final Clock clock;

    /**
     * Settings record holding timeout, batch size and max unknown seconds.
     */
    private final HoldRequestTimeoutSettings settings;

    /**
     * Keyset paging cursor: advances to the last processed id on a full page,
     * resets to {@code 0} on a short page so the sweep round-robins the
     * table instead of starving orders past the first page.
     */
    private final AtomicLong cursor = new AtomicLong(0L);

    /**
     * Builds the service with collaborators and configuration settings.
     *
     * @param repository repository used to page through timed-out orders
     * @param holdService service applying the guarded transition
     * @param queryClient client querying Accounting for order holds
     * @param applicationClock clock providing current instant and zone
     * @param timeoutSettings configuration settings record
     */
    @Autowired
    public HoldRequestTimeoutServiceImpl(
            OrderRepository repository,
            OrderHoldService holdService,
            BankHoldQueryClient queryClient,
            Clock applicationClock,
            HoldRequestTimeoutSettings timeoutSettings) {
        this.orderRepository = repository;
        this.orderHoldService = holdService;
        this.bankHoldQueryClient = queryClient;
        this.clock = applicationClock;
        this.settings = timeoutSettings;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void expireTimedOutHoldRequests() {
        LocalDateTime cutoff = LocalDateTime.ofInstant(clock.instant(), clock.getZone())
                .minusSeconds(settings.timeoutSeconds());

        List<OrderEntity> page = orderRepository.findTimedOutHoldRequests(
                OrderStatus.HOLD_REQUESTED, cutoff, cursor.get(), Limit.of(settings.batchSize()));

        for (OrderEntity order : page) {
            try {
                processTimedOutOrder(order);
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping hold request timeout handling for orderId={} after an unexpected failure: {}",
                        order.getId(), ex.getMessage());
            }
        }

        if (page.size() == settings.batchSize()) {
            cursor.set(page.get(page.size() - 1).getId());
        } else {
            cursor.set(0L);
        }
    }

    /**
     * Checks if the order has been in {@code HOLD_REQUESTED} longer than
     * max-unknown-seconds using {@link OrderEntity#getUpdatedAt()}.
     *
     * @param order candidate order
     * @return true if duration in HOLD_REQUESTED exceeds cap
     */
    private boolean isPastMaxUnknownDuration(OrderEntity order) {
        LocalDateTime timestamp = order.getUpdatedAt() != null ? order.getUpdatedAt() : order.getCreatedAt();
        if (timestamp == null) {
            return false;
        }
        LocalDateTime maxUnknownCutoff = LocalDateTime.ofInstant(clock.instant(), clock.getZone())
                .minusSeconds(settings.maxUnknownSeconds());
        return timestamp.isBefore(maxUnknownCutoff);
    }

    /**
     * Processes one order in {@code HOLD_REQUESTED} that exceeded timeout.
     * Queries Accounting outside any database transaction before acting.
     *
     * @param order timed-out order candidate
     */
    private void processTimedOutOrder(OrderEntity order) {
        if (!settings.queryAccounting()) {
            orderHoldService.expireHold(order.getId());
            LOGGER.info("Expired timed out hold request: orderId={}", order.getId());
            return;
        }
        if (order.getOrganizationId() == null) {
            LOGGER.error("Cannot query hold for orderId={}: organizationId is null", order.getId());
            return;
        }

        BankHoldStatusResponseDto response;
        try {
            response = bankHoldQueryClient.getHoldByOrder(
                    order.getCourseId(), order.getStudentId(), order.bankOrderId(), order.getOrganizationId());
        } catch (BankHoldNotFoundException ex) {
            LOGGER.info("No hold found in Accounting for orderId={}, expiring order: {}",
                    order.getId(), ex.getMessage());
            orderHoldService.expireHold(order.getId());
            return;
        } catch (RuntimeException ex) {
            handleAccountingUnreachable(order, ex);
            return;
        }

        if (response == null || response.status() == null) {
            handleEmptyResponse(order);
            return;
        }

        applyHoldStatus(order, response);
    }

    private void handleAccountingUnreachable(OrderEntity order, RuntimeException ex) {
        if (isPastMaxUnknownDuration(order)) {
            LOGGER.warn("Accounting unreachable for orderId={} ({}); expired order without an answer from Accounting "
                    + "after exceeding max-unknown-seconds (any orphan hold lapses by its own lifetime in Accounting)",
                    order.getId(), ex.getMessage());
            orderHoldService.expireHold(order.getId());
        } else {
            LOGGER.warn("Accounting unreachable when querying hold for orderId={}; left untouched for next run: {}",
                    order.getId(), ex.getMessage());
        }
    }

    private void handleEmptyResponse(OrderEntity order) {
        if (isPastMaxUnknownDuration(order)) {
            LOGGER.warn("Empty response from Accounting for orderId={}; expired order without an answer from Accounting "
                    + "after exceeding max-unknown-seconds (any orphan hold lapses by its own lifetime in Accounting)",
                    order.getId());
            orderHoldService.expireHold(order.getId());
        } else {
            LOGGER.warn("Empty response from Accounting for orderId={}; left untouched for next run", order.getId());
        }
    }

    /**
     * Applies the resolved Accounting hold status to the timed-out order.
     *
     * @param order timed-out order
     * @param response Accounting hold status response
     */
    private void applyHoldStatus(OrderEntity order, BankHoldStatusResponseDto response) {
        switch (response.status()) {
            case PENDING -> {
                if (response.expiresAt() != null && !response.expiresAt().isAfter(clock.instant())) {
                    LOGGER.info("Hold in Accounting for orderId={} is PENDING but already expired at {}; expiring order",
                            order.getId(), response.expiresAt());
                    orderHoldService.expireHold(order.getId());
                } else {
                    LOGGER.info("Recovered active PENDING hold for orderId={}, holdId={}; "
                            + "applying grant and requesting provision", order.getId(), response.holdId());
                    orderHoldService.applyHoldGranted(order.getId(), null, response.holdId(), response.expiresAt());
                }
            }
            case RELEASED -> {
                LOGGER.info("Hold in Accounting for orderId={} was RELEASED; expiring order", order.getId());
                orderHoldService.expireHold(order.getId());
            }
            case COMMITTED -> LOGGER.error("Hold COMMITTED while order is still HOLD_REQUESTED; "
                    + "anomaly for manual review: orderId={}, holdId={}", order.getId(), response.holdId());
            case UNKNOWN -> handleUnknownHoldStatus(order);
            default -> handleUnrecognizedHoldStatus(order, response.status());
        }
    }

    private void handleUnknownHoldStatus(OrderEntity order) {
        if (isPastMaxUnknownDuration(order)) {
            LOGGER.warn("Accounting returned UNKNOWN hold status for orderId={}; expired order without an answer "
                    + "from Accounting after exceeding max-unknown-seconds (any orphan hold lapses by its own lifetime)",
                    order.getId());
            orderHoldService.expireHold(order.getId());
        } else {
            LOGGER.warn("Accounting returned UNKNOWN hold status for orderId={}; "
                    + "left untouched for next run", order.getId());
        }
    }

    private void handleUnrecognizedHoldStatus(OrderEntity order, BankHoldStatus status) {
        if (isPastMaxUnknownDuration(order)) {
            LOGGER.warn("Unrecognized hold status for orderId={}: {}; expired order without an answer from Accounting "
                    + "after exceeding max-unknown-seconds (any orphan hold lapses by its own lifetime)",
                    order.getId(), status);
            orderHoldService.expireHold(order.getId());
        } else {
            LOGGER.warn("Unrecognized hold status for orderId={}: {}; left untouched for next run",
                    order.getId(), status);
        }
    }
}

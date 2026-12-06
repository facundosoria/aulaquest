package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Mock-transport simulation of Accounting deactivating a student's account in
 * a course (US-9472 T06). Accounting then releases every pending hold of the
 * account on its own and answers each one with a {@code HOLD_RELEASED}
 * ({@code ACCOUNT_DEACTIVATED}) that carries no {@code correlationId}. This
 * double releases the holds in {@link MockBankBalances} and routes those
 * replies through the same {@link AccountingHoldEventHandler} seam a real
 * consumer would use, off the calling thread through
 * {@link LoopbackDispatcher#dispatch}. It is a bean of its own, apart from
 * {@link MockBankHoldClient}, because that one is the {@code BankHoldClient}
 * that tests replace with a Mockito double.
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class MockBankDeactivationSimulator {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockBankDeactivationSimulator.class);

    /**
     * Envelope {@code eventType} of the release Accounting reports.
     */
    private static final String EVENT_TYPE_HOLD_RELEASED = "HOLD_RELEASED";

    /**
     * Release reason Accounting reports when it deactivates an account; only
     * logged, since {@link HoldEventDto} does not carry it.
     */
    private static final String ACCOUNT_DEACTIVATED_REASON = "ACCOUNT_DEACTIVATED";

    /**
     * Pending holds and balances of the mock Bank.
     */
    private final MockBankBalances balances;

    /**
     * Dispatcher running each reply off the calling thread.
     */
    private final LoopbackDispatcher loopbackDispatcher;

    /**
     * Shared seam the synthetic replies are routed through.
     */
    private final AccountingHoldEventHandler accountingHoldEventHandler;

    /**
     * Builds the simulator. {@code eventHandler} is injected {@code @Lazy},
     * like in {@link MockBankHoldClient}: it is not needed before the first
     * simulated deactivation.
     *
     * @param mockBalances pending holds and balances of the mock Bank
     * @param dispatcher dispatcher running each reply off the calling thread
     * @param eventHandler shared seam the synthetic replies are routed through
     */
    public MockBankDeactivationSimulator(MockBankBalances mockBalances, LoopbackDispatcher dispatcher,
            @Lazy AccountingHoldEventHandler eventHandler) {
        this.balances = mockBalances;
        this.loopbackDispatcher = dispatcher;
        this.accountingHoldEventHandler = eventHandler;
    }

    /**
     * Releases every pending hold of a student in a course and routes, for
     * each one, a {@code HOLD_RELEASED} with no {@code correlationId}.
     *
     * @param studentId student whose account is deactivated
     * @param courseId course of the account
     * @return the identifiers of the released holds, empty if there were none
     */
    public List<String> deactivateAccount(String studentId, String courseId) {
        List<MockBankBalances.ReleasedHold> released = balances.releaseAllWithOrganizations(studentId, courseId);
        released.forEach(this::routeRelease);
        return released.stream().map(MockBankBalances.ReleasedHold::holdId).toList();
    }

    /**
     * Routes, off the calling thread, the uncorrelated {@code HOLD_RELEASED}
     * of one hold released by the deactivation.
     *
     * @param releasedHold the released hold, with its organization
     */
    private void routeRelease(MockBankBalances.ReleasedHold releasedHold) {
        LOGGER.info("[MOCK] Hold released: holdId={}, reasonCode={}", releasedHold.holdId(), ACCOUNT_DEACTIVATED_REASON);
        loopbackDispatcher.dispatch(() -> accountingHoldEventHandler.handle(
                EventEnvelope.of(EVENT_TYPE_HOLD_RELEASED, MockBankHoldClient.PRODUCER,
                        new HoldEventDto(null, releasedHold.holdId(), null, null, null, null))
                        .withOrganization(releasedHold.organizationId())));
    }
}

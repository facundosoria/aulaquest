package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link MockBankDeactivationSimulator} (US-9472 T06): a
 * simulated account deactivation releases the account's pending holds and
 * routes one uncorrelated {@code HOLD_RELEASED} per hold through the handler,
 * off the calling thread and without a transaction.
 */
@ExtendWith(MockitoExtension.class)
class MockBankDeactivationSimulatorTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final long DELIVERY_TIMEOUT_MS = 2000L;
    private static final long DELIVERY_GRACE_MS = 200L;

    @Mock
    private AccountingHoldEventHandler accountingHoldEventHandler;

    private final MessagingProperties messagingProperties = new MessagingProperties();
    private ThreadPoolTaskExecutor executor;
    private MockBankBalances balances;
    private MockBankDeactivationSimulator simulator;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("saga-loopback-deactivation-test-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.initialize();
        messagingProperties.getMock().getBank().setDefaultBalance(new BigDecimal("1000"));
        balances = new MockBankBalances(messagingProperties);
        simulator = new MockBankDeactivationSimulator(balances, new LoopbackDispatcher(executor),
                accountingHoldEventHandler);
    }

    private void reserveHold(String holdId, String studentId, String courseId, String amount) {
        balances.tryReserve(holdId, studentId, courseId, new BigDecimal(amount), null, null, null,
                TestOrganizations.ORG_A);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    @DisplayName("deactivateAccount: releases every pending hold of the account with an uncorrelated HOLD_RELEASED")
    void deactivateAccount_shouldReleaseThePendingHoldsOfTheAccount() {
        reserveHold("hld-mock-42", "s1", COURSE_ID, "350");
        reserveHold("hld-mock-goal-s1-" + COURSE_ID, "s1", COURSE_ID, "40");
        reserveHold("hld-mock-goal-s2-" + COURSE_ID, "s2", COURSE_ID, "40");
        reserveHold("hld-mock-goal-s1-OTHER", "s1", "OTHER", "40");

        List<String> released = simulator.deactivateAccount("s1", COURSE_ID);

        assertThat(released).containsExactlyInAnyOrder("hld-mock-42", "hld-mock-goal-s1-" + COURSE_ID);
        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingHoldEventHandler, timeout(DELIVERY_TIMEOUT_MS).times(2)).handle(envelopeCaptor.capture());
        assertThat(envelopeCaptor.getAllValues()).extracting(EventEnvelope::organizationId)
                .containsOnly(TestOrganizations.ORG_A);
        assertThat(envelopeCaptor.getAllValues()).extracting(EventEnvelope::eventType).containsOnly("HOLD_RELEASED");
        assertThat(envelopeCaptor.getAllValues()).extracting(envelope -> (HoldEventDto) envelope.payload())
                .allSatisfy(payload -> assertThat(payload.correlationId()).isNull())
                .extracting(HoldEventDto::holdId)
                .containsExactlyInAnyOrderElementsOf(released);
        assertThat(balances.balanceOf("s1", COURSE_ID))
                .hasValueSatisfying(balance -> assertThat(balance).isEqualByComparingTo("1000"));
        assertThat(balances.amountOf("hld-mock-goal-s2-" + COURSE_ID)).isPresent();
        assertThat(balances.amountOf("hld-mock-goal-s1-OTHER")).isPresent();
    }

    @Test
    @DisplayName("deactivateAccount: works without an active transaction")
    void deactivateAccount_shouldNotRequireATransaction() {
        reserveHold("hld-mock-42", "s1", COURSE_ID, "350");

        assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();
        assertThat(simulator.deactivateAccount("s1", COURSE_ID)).containsExactly("hld-mock-42");
        verify(accountingHoldEventHandler, timeout(DELIVERY_TIMEOUT_MS)).handle(any());
    }

    @Test
    @DisplayName("deactivateAccount: an account without pending holds releases nothing and routes nothing")
    void deactivateAccount_shouldRouteNothing_whenTheAccountHasNoPendingHolds() {
        assertThat(simulator.deactivateAccount("s1", COURSE_ID)).isEmpty();

        verify(accountingHoldEventHandler, after(DELIVERY_GRACE_MS).never()).handle(any());
    }
}

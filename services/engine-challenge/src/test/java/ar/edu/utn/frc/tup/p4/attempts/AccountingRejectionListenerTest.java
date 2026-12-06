package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.AccountingAdjustmentAmounts;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingLifeLedgerHandler;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeDepletionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeHoldReleaseRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingReversalRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.ObjectMapper;

/** Contract checks for the isolated Accounting rejection adapter. */
@ExtendWith(MockitoExtension.class)
class AccountingRejectionListenerTest {
    private static final UUID EVENT_ID = UUID.fromString("9b2f6c1e-3d4a-4f8b-a1c2-7e5d9f0b3a12");
    private static final UUID CLOSURE_ID = UUID.fromString("f3a91c02-4b7e-4d18-9c3a-1e8f2b5d6a91");
    private static final UUID STUDENT_ID = UUID.fromString("8d1e4b2a-5c3f-4e7d-9a1b-2c3d4e5f6a7b");
    private static final UUID COURSE_ID = UUID.fromString("1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d");
    private static final UUID ATTEMPT_ID = UUID.fromString("c7d8e9f0-1a2b-4c3d-8e4f-5a6b7c8d9e0f");
    private static final String LIFE_HOLD_ID = "4b7d1f60-9c2e-4a11-8f5d-2e6a1c9b0d33";
    private static final String RELEASED_AT = "2026-11-07T10:00:00Z";

    @Mock
    private AccountingRejectionRecorder recorder;

    @Mock
    private AccountingSettlementRecorder settlements;

    @Mock
    private AccountingReversalRecorder reversals;

    @Mock
    private AccountingLifeDepletionRecorder depletionRecorder;

    @Mock
    private RectificationPublication rectifications;

    @Mock
    private AccountingLifeHoldReleaseRecorder lifeHoldReleases;

    private AccountingLifeLedgerHandler lifeLedger;

    private AccountingRejectionListener listener;

    @BeforeEach
    void setUp() {
        lifeLedger = new AccountingLifeLedgerHandler(depletionRecorder, lifeHoldReleases);
        listener = new AccountingRejectionListener(new ObjectMapper(), recorder, settlements, reversals,
                rectifications, Mockito.mock(EventOrganizationGuard.class), lifeLedger);
    }

    @Test
    void malformedAndUnrelatedMessagesAreAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage("not-json"))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage("{\"event_type\":\"LIQUIDATION_REJECTED\",\"event_version\":1,\"payload\":{}}"))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage("{\"event_id\":\"" + EVENT_ID + "\",\"producer\":\""
                + AccountingRejectionListener.ACCOUNTING_PRODUCER
                + "\",\"event_type\":\"LIQUIDATION_REJECTED\",\"payload\":" + rejectionPayload() + "}"))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        listener.onMessage(envelope("another-service", "LIQUIDATION_REJECTED", "1", rejectionPayload()));
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                "LIQUIDATION_SETTLED", "1", rejectionPayload()));
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", "{}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(recorder);
        verifyNoInteractions(settlements);
    }

    @Test
    void unsupportedVersionIsAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage(envelope(
                AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "2", rejectionPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(
                AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "2", confirmationPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(recorder);
        verifyNoInteractions(settlements);
    }

    @Test
    void nonIntegerVersionsAreAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "\"1\"", rejectionPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1.5", confirmationPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(recorder);
        verifyNoInteractions(settlements);
    }

    @Test
    void validRejectionDelegatesWithItsCorrelationAndInvalidFields() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", rejectionPayload()));

        verify(recorder).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), eq("INVALID_PAYLOAD"), eq("[\"resources\"]"));
        verifyNoInteractions(settlements);
    }

    @Test
    void aSettlementAboutAnotherOrganizationsAttemptIsSkipped() {
        AttemptRepository attempts = Mockito.mock(AttemptRepository.class);
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                AttemptEntity.builder().id(ATTEMPT_ID).organizationId(TestOrganizations.OTHER).build()));
        AccountingRejectionListener guarded = new AccountingRejectionListener(new ObjectMapper(), recorder,
                settlements, reversals, rectifications, new EventOrganizationGuard(
                        Mockito.mock(ChallengeRepository.class), attempts), lifeLedger);

        assertThatThrownBy(() -> guarded.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", confirmationPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> guarded.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", rejectionPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(recorder, settlements, reversals);
    }

    @Test
    void validConfirmationDelegatesWithoutReason() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", confirmationPayload()));

        verify(settlements).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID));
        verifyNoInteractions(recorder);
    }

    @Test
    void anAccountingEventWithoutOrganizationIsRejectedForRetry() {
        EventOrganizationGuard guard = new EventOrganizationGuard(
                Mockito.mock(ChallengeRepository.class), Mockito.mock(AttemptRepository.class));
        AccountingRejectionListener guarded = new AccountingRejectionListener(new ObjectMapper(), recorder,
                settlements, reversals, rectifications, guard, lifeLedger);

        assertThatThrownBy(() -> guarded.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", confirmationPayload(), false)))
                .isInstanceOf(MissingEventOrganizationException.class);
    }

    @Test
    void confirmationForAbortedClosureDelegates() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", confirmationPayload()));

        verify(settlements).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID));
    }

    @Test
    void rejectionWithoutInvalidFieldsDelegatesWithNull() {
        String payload = "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"reason\":\"ACCOUNT_NOT_FOUND\"}";

        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", payload));

        verify(recorder).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), eq("ACCOUNT_NOT_FOUND"), isNull());
    }

    @Test
    void malformedIdentifiersAndPayloadsAreAcknowledged() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1",
                rejectionPayload().replace(CLOSURE_ID.toString(), "not-a-uuid"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1",
                "{\"correlation_id\":\"" + CLOSURE_ID + "\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1",
                rejectionPayload().replace("[\"resources\"]", "\"resources\""))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                confirmationPayload().replace(CLOSURE_ID.toString(), "not-a-uuid"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                "{\"correlation_id\":\"" + CLOSURE_ID + "\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", "{}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(recorder);
        verifyNoInteractions(settlements);
    }

    @Test
    void permanentRecorderFailuresAreAcknowledged() {
        doThrow(new IllegalArgumentException("Unknown closure reference: " + CLOSURE_ID))
                .when(recorder).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                        eq(STUDENT_ID), eq(COURSE_ID), eq("INVALID_PAYLOAD"), eq("[\"resources\"]"));

        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", rejectionPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verify(recorder).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), eq("INVALID_PAYLOAD"), eq("[\"resources\"]"));
    }

    @Test
    void transientRecorderFailuresRemainRetryable() {
        doThrow(new DataAccessResourceFailureException("connection reset"))
                .when(recorder).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                        eq(STUDENT_ID), eq(COURSE_ID), eq("INVALID_PAYLOAD"), eq("[\"resources\"]"));

        assertThatThrownBy(() -> listener.onMessage(envelope(
                AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", rejectionPayload())))
                .isInstanceOf(DataAccessResourceFailureException.class)
                .hasMessage("connection reset");
    }

    @Test
    void transientSettlementFailuresRemainRetryable() {
        doThrow(new DataAccessResourceFailureException("connection reset"))
                .when(settlements).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                        eq(STUDENT_ID), eq(COURSE_ID));

        assertThatThrownBy(() -> listener.onMessage(envelope(
                AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", confirmationPayload())))
                .isInstanceOf(DataAccessResourceFailureException.class)
                .hasMessage("connection reset");
    }

    @Test
    void validAppliedReversalDelegatesToTheReversalRecorder() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REVERSED, "1", confirmationPayload()));

        verify(reversals).recordApplied(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID));
        verifyNoInteractions(recorder);
        verifyNoInteractions(settlements);
    }

    @Test
    void validRejectedReversalDelegatesWithItsReason() {
        String payload = "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"reason\":\"REVERSAL_BLOCKED_BY_PENDING_HOLDS\"}";

        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REVERSAL_REJECTED, "1", payload));

        verify(reversals).recordRejected(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), eq("REVERSAL_BLOCKED_BY_PENDING_HOLDS"));
        verifyNoInteractions(recorder);
        verifyNoInteractions(settlements);
    }

    @Test
    void unsupportedReversalVersionIsAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REVERSED, "2", confirmationPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(reversals);
    }

    @Test
    void transientReversalFailuresRemainRetryable() {
        doThrow(new DataAccessResourceFailureException("connection reset"))
                .when(reversals).recordApplied(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                        eq(STUDENT_ID), eq(COURSE_ID));

        assertThatThrownBy(() -> listener.onMessage(envelope(
                AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REVERSED, "1", confirmationPayload())))
                .isInstanceOf(DataAccessResourceFailureException.class)
                .hasMessage("connection reset");
    }

    @Test
    void adjustmentAnswersDelegateWithTheirRevisionAndCoins() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTED, "1", confirmationPayload().replace("}",
                        ",\"result_revision\":2,\"coins_delta\":-10.00,\"coins_total\":0,\"life_delta\":-1}")));
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTMENT_REJECTED, "1", confirmationPayload().replace("}",
                        ",\"reason\":\"ATTEMPT_NOT_SETTLED\"}")));

        verify(rectifications).recordAdjusted(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), eq(2),
                argThat((AccountingAdjustmentAmounts amounts) -> amounts.coinsDelta().compareTo(new BigDecimal("-10")) == 0
                        && amounts.coinsTotal().signum() == 0 && amounts.lifeDelta() == -1));
        // result_revision is absent when Accounting could not read it.
        verify(rectifications).recordRejected(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), isNull(),
                eq("ATTEMPT_NOT_SETTLED"));
    }

    @Test
    void adjustmentWithoutCoinsIsAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTED, "1", confirmationPayload())))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(rectifications);
    }

    @Test
    void confirmationWithLifeDeltaAndReasonDelegatesToExtendedSettlementRecorder() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                confirmationPayload().replace("}", ",\"life_delta\":-1,\"net_life_delta\":-1,"
                        + "\"result_revision\":0,\"outcome_version\":1,\"settlement_status\":\"SETTLED\","
                        + "\"life_reason\":\"LIFE_CONSUMED\"}")));

        verify(settlements).record(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID), eq(
                        new AccountingSettlementRecorder.SettlementOutcomeDetails(-1, "LIFE_CONSUMED", 1, "SETTLED")));
    }

    @Test
    void confirmationWithContradictoryLifeDeltaOrNonInitialRevisionIsSkipped() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                confirmationPayload().replace("}", ",\"life_delta\":-1,\"net_life_delta\":0}"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                confirmationPayload().replace("}", ",\"result_revision\":2,\"life_delta\":0}")));

        verify(settlements).record(EVENT_ID, CLOSURE_ID, ATTEMPT_ID, STUDENT_ID, COURSE_ID);
    }

    @Test
    void legacyLifeDeltaWithoutVersionDoesNotBecomeAuthoritative() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                confirmationPayload().replace("}", ",\"life_delta\":0,\"net_life_delta\":0}")));

        verify(settlements).record(EVENT_ID, CLOSURE_ID, ATTEMPT_ID, STUDENT_ID, COURSE_ID);
    }

    @Test
    void adjustmentWithNetLifeDeltaAndReasonDelegatesToExtendedRectificationRecorder() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTED, "1", confirmationPayload().replace("}",
                        ",\"result_revision\":2,\"coins_delta\":10.00,\"coins_total\":20.00,"
                                + "\"life_delta\":1,\"net_life_delta\":0,\"life_reason\":\"RECTIFIED_PASSED\","
                                + "\"outcome_version\":2,\"settlement_status\":\"RECTIFIED\"}")));

        verify(rectifications).recordAdjusted(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID), eq(STUDENT_ID), eq(COURSE_ID), eq(2),
                argThat((RectificationPublication.AdjustedOutcome outcome) -> outcome.coinsDelta().compareTo(new BigDecimal("10")) == 0
                        && outcome.coinsTotal().compareTo(new BigDecimal("20")) == 0
                        && Integer.valueOf(1).equals(outcome.lifeDelta())
                        && Integer.valueOf(0).equals(outcome.netLifeDelta())
                        && "RECTIFIED_PASSED".equals(outcome.lifeReason())));
    }

    @Test
    void reversalWithNetLifeDeltaAndReasonDelegatesToExtendedReversalRecorder() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REVERSED, "1", confirmationPayload().replace("}",
                        ",\"result_revision\":0,\"life_delta\":1,\"net_life_delta\":0,"
                                + "\"life_reason\":\"REVERSED\",\"outcome_version\":2,"
                                + "\"settlement_status\":\"REVERSED\"}")));

        verify(reversals).recordApplied(eq(EVENT_ID), eq(CLOSURE_ID), eq(ATTEMPT_ID),
                eq(STUDENT_ID), eq(COURSE_ID),
                eq(AccountingReversalRecorder.ReversalOutcomeDetails.applied(0, 1, 0, "REVERSED", 2)));
    }

    @Test
    void everyAccountingLifeHoldReleaseReasonIsAcceptedWithoutACorrelationId() {
        for (String reason : List.of("CHALLENGE_APPROVED", "SHIELD_APPLIED", "ACCOUNT_DEACTIVATED",
                "CHALLENGE_ABORTED", "STALE_RESERVATION", "TECHNICAL_RESERVATION_RELEASE")) {
            listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                    AccountingRejectionListener.LIFE_HOLD_RELEASED, "1", lifeHoldReleasePayload(reason)));

            verify(lifeHoldReleases).record(eq(EVENT_ID), eq(ATTEMPT_ID), eq(LIFE_HOLD_ID), eq(reason),
                    eq(Instant.parse(RELEASED_AT)));
        }
        verifyNoInteractions(recorder, settlements, reversals, rectifications);
    }

    @Test
    void aLifeHoldReleaseWithoutAnAttemptIsAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_HOLD_RELEASED, "1",
                lifeHoldReleasePayload("TECHNICAL_RESERVATION_RELEASE").replace(
                        "\"challenge_id\":\"" + ATTEMPT_ID + "\",", ""))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_HOLD_RELEASED, "1",
                lifeHoldReleasePayload("TECHNICAL_RESERVATION_RELEASE").replace(
                        "\"released_at\":\"" + RELEASED_AT + "\",", ""))))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(lifeHoldReleases);
    }

    @Test
    void aLifeHoldReleaseWithAMalformedInstantIsAcknowledgedWithoutRecording() {
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_HOLD_RELEASED, "1",
                lifeHoldReleasePayload("TECHNICAL_RESERVATION_RELEASE").replace(RELEASED_AT, "not-an-instant"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_HOLD_RELEASED, "1",
                lifeHoldReleasePayload("TECHNICAL_RESERVATION_RELEASE").replace(RELEASED_AT, "2026-11-07"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(lifeHoldReleases);
    }

    @Test
    void aLifeHoldReleaseAboutAnotherOrganizationsAttemptIsSkipped() {
        AttemptRepository attempts = Mockito.mock(AttemptRepository.class);
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                AttemptEntity.builder().id(ATTEMPT_ID).organizationId(TestOrganizations.OTHER).build()));
        AccountingRejectionListener guarded = new AccountingRejectionListener(new ObjectMapper(), recorder,
                settlements, reversals, rectifications, new EventOrganizationGuard(
                        Mockito.mock(ChallengeRepository.class), attempts), lifeLedger);

        assertThatThrownBy(() -> guarded.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_HOLD_RELEASED, "1",
                lifeHoldReleasePayload("TECHNICAL_RESERVATION_RELEASE"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(lifeHoldReleases);
    }

    @Test
    void lifeDebitedToZeroDelegatesToDepletionRecorder() {
        listener.onMessage(lifeDebitedEnvelope());

        verify(depletionRecorder).recordDepletion(EVENT_ID, ATTEMPT_ID, STUDENT_ID, COURSE_ID,
                Instant.parse("2026-11-12T10:00:00Z"));
    }

    @Test
    void lifeDebitedIgnoresRemainingLivesAndOtherMovements() {
        listener.onMessage(lifeDebitedEnvelope().replace("\"current_lives\":0", "\"current_lives\":1"));
        listener.onMessage(lifeDebitedEnvelope().replace("CHALLENGE_DEDUCT", "OTHER_DEBIT"));

        verifyNoInteractions(depletionRecorder);
    }

    @Test
    void lifeDebitedParksMalformedLivesOrTimestamp() {
        assertThatThrownBy(() -> listener.onMessage(lifeDebitedEnvelope()
                .replace("\"current_lives\":0", "\"current_lives\":\"zero\"")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(lifeDebitedEnvelope()
                .replace("2026-11-12T10:00:00Z", "bad-timestamp")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(depletionRecorder);
    }

    @Test
    void lifeMovementReversedDelegatesOnlyForLifeReversal() {
        String reversalPayload = "{\"movement_type\":\"LIFE_REVERSAL\",\"source_reference_id\":\""
                + ATTEMPT_ID + "\"}";
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_MOVEMENT_REVERSED, "1", reversalPayload));

        verify(depletionRecorder).recordReversal(ATTEMPT_ID);

        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIFE_MOVEMENT_REVERSED, "1",
                reversalPayload.replace("LIFE_REVERSAL", "OTHER_REVERSAL")));

        verify(depletionRecorder, times(1)).recordReversal(any());
    }

    @Test
    void confirmationRecordsAbortedSettlement() {
        listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                confirmationPayload().replace("}", ",\"life_delta\":0,\"net_life_delta\":0,"
                        + "\"result_revision\":0,\"outcome_version\":1,\"settlement_status\":\"ABORTED\","
                        + "\"life_reason\":\"ABORTED_NO_LIFE\"}")));

        verify(settlements).record(EVENT_ID, CLOSURE_ID, ATTEMPT_ID, STUDENT_ID, COURSE_ID,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(0, "ABORTED_NO_LIFE", 1, "ABORTED"));
    }

    @Test
    void confirmationParksMalformedLifeReasonOrEnvelope() {
        for (String lifeReason : List.of("123", "\"   \"", "\"" + "X".repeat(65) + "\"")) {
            assertThatThrownBy(() -> listener.onMessage(envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                    AccountingRejectionListener.LIQUIDATION_APPLIED, "1",
                    confirmationPayload().replace("}", ",\"life_reason\":" + lifeReason + "}"))))
                    .isInstanceOf(UnprocessableChallengeEventException.class);
        }
        assertThatThrownBy(() -> listener.onMessage("{\"event_id\":{},\"producer\":\""
                + AccountingRejectionListener.ACCOUNTING_PRODUCER + "\",\"event_type\":\""
                + AccountingRejectionListener.LIQUIDATION_APPLIED + "\",\"event_version\":2,\"payload\":{}}"))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(settlements);
    }

    private String lifeDebitedEnvelope() {
        String payload = "{\"movement_type\":\"CHALLENGE_DEDUCT\",\"current_lives\":0,"
                + "\"source_reference_id\":\"" + ATTEMPT_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\"}";
        return "{\"event_id\":\"" + EVENT_ID + "\",\"producer\":\""
                + AccountingRejectionListener.ACCOUNTING_PRODUCER + "\",\"event_type\":\""
                + AccountingRejectionListener.LIFE_DEBITED + "\",\"event_version\":1,"
                + "\"timestamp\":\"2026-11-12T10:00:00Z\",\"payload\":" + payload + "}";
    }

    private String rejectionPayload() {
        return "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"reason\":\"INVALID_PAYLOAD\",\"invalid_fields\":[\"resources\"]}";
    }

    private String confirmationPayload() {
        return "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID + "\"}";
    }

    // The life-hold payload Accounting publishes: the attempt travels as challenge_id and there
    // is no correlation id because nobody requested the release.
    private String lifeHoldReleasePayload(String releaseReason) {
        return "{\"challenge_id\":\"" + ATTEMPT_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"life_hold_id\":\"" + LIFE_HOLD_ID
                + "\",\"status\":\"RELEASED\",\"released_at\":\"" + RELEASED_AT
                + "\",\"release_reason\":\"" + releaseReason + "\"}";
    }

    private String envelope(String producer, String type, String version, String payload) {
        return envelope(producer, type, version, payload, true);
    }

    private String envelope(String producer, String type, String version, String payload, boolean includeOrganization) {
        String organization = includeOrganization
                ? "\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION_ID + "\","
                : "";
        return "{\"event_id\":\"" + EVENT_ID + "\"," + organization + "\"producer\":\"" + producer
                + "\",\"event_type\":\"" + type + "\",\"event_version\":" + version
                + ",\"payload\":" + payload + "}";
    }
}

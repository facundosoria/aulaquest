package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import ar.edu.utn.frc.tup.p4.attempts.events.AccountingLifeLedgerHandler;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeDepletionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeHoldReleaseRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingReversalRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

/**
 * Isolated unit test suite for fault tolerance and edge cases in
 * {@link AccountingRejectionListener}.
 *
 * <p>Validates poison pill resilience, malformed field types, null payloads,
 * unhandled events, and version validation.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AccountingRejectionListenerResilienceTest {

    private static final UUID EVENT_ID = UUID.fromString("9b2f6c1e-3d4a-4f8b-a1c2-7e5d9f0b3a12");
    private static final UUID CLOSURE_ID = UUID.fromString("f3a91c02-4b7e-4d18-9c3a-1e8f2b5d6a91");
    private static final UUID STUDENT_ID = UUID.fromString("8d1e4b2a-5c3f-4e7d-9a1b-2c3d4e5f6a7b");
    private static final UUID COURSE_ID = UUID.fromString("1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d");
    private static final UUID ATTEMPT_ID = UUID.fromString("c7d8e9f0-1a2b-4c3d-8e4f-5a6b7c8d9e0f");

    @Mock
    private AccountingRejectionRecorder recorder;

    @Mock
    private AccountingSettlementRecorder settlements;

    @Mock
    private AccountingReversalRecorder reversals;

    @Mock
    private RectificationPublication rectifications;

    @Mock
    private AccountingLifeHoldReleaseRecorder lifeHoldReleases;

    private AccountingRejectionListener listener;

    @BeforeEach
    void setUp() {
        listener = new AccountingRejectionListener(
                new ObjectMapper(), recorder, settlements, reversals, rectifications,
                org.mockito.Mockito.mock(EventOrganizationGuard.class),
                new AccountingLifeLedgerHandler(
                        org.mockito.Mockito.mock(AccountingLifeDepletionRecorder.class), lifeHoldReleases));
    }

    @Test
    @DisplayName("Should skip message when event_version is missing or not an integer")
    void shouldSkipWhenEventVersionInvalid() {
        String missingVersion = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "null", confirmationPayload());
        String stringVersion = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "\"v1\"", confirmationPayload());

        assertThatThrownBy(() -> listener.onMessage(missingVersion))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(stringVersion))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(settlements, recorder, reversals, rectifications);
    }

    @Test
    @DisplayName("Should skip message when event_version is unsupported")
    void shouldSkipWhenEventVersionUnsupported() {
        String unsupportedVersion = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "99", confirmationPayload());

        assertThatThrownBy(() -> listener.onMessage(unsupportedVersion))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(settlements, recorder, reversals, rectifications);
    }

    @Test
    @DisplayName("Should skip message when producer is unknown")
    void shouldSkipWhenProducerIsUnknown() {
        String unknownProducer = envelope("tema-99-unknown-service",
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", confirmationPayload());

        listener.onMessage(unknownProducer);

        verifyNoInteractions(settlements, recorder, reversals, rectifications);
    }

    @Test
    @DisplayName("Should skip message when event_type is unhandled")
    void shouldSkipWhenEventTypeIsUnhandled() {
        String unhandledType = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                "UNKNOWN_EVENT_TYPE", "1", confirmationPayload());

        listener.onMessage(unhandledType);

        verifyNoInteractions(settlements, recorder, reversals, rectifications);
    }

    @Test
    @DisplayName("Should skip message when payload is null or missing")
    void shouldSkipWhenPayloadIsNull() {
        String nullPayload = "{\"event_id\":\"" + EVENT_ID + "\",\"producer\":\""
                + AccountingRejectionListener.ACCOUNTING_PRODUCER
                + "\",\"event_type\":\"" + AccountingRejectionListener.LIQUIDATION_APPLIED
                + "\",\"event_version\":1,\"payload\":null}";

        assertThatThrownBy(() -> listener.onMessage(nullPayload))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(settlements, recorder, reversals, rectifications);
    }

    @Test
    @DisplayName("Should skip message when UUID fields are malformed")
    void shouldSkipWhenUuidIsMalformed() {
        String invalidUuidPayload = "{\"correlation_id\":\"not-a-uuid\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID + "\"}";
        String message = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_APPLIED, "1", invalidUuidPayload);

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(settlements, recorder, reversals, rectifications);
    }

    @Test
    @DisplayName("Should skip adjustment message when result_revision is not an integer")
    void shouldSkipWhenResultRevisionNotAnInteger() {
        String payload = confirmationPayload().replace("}",
                ",\"result_revision\":\"second\",\"coins_delta\":10.00,\"coins_total\":50}");
        String message = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTED, "1", payload);

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(rectifications);
    }

    @Test
    @DisplayName("Should skip adjustment message when life_delta is not an integer")
    void shouldSkipWhenLifeDeltaNotAnInteger() {
        String payload = confirmationPayload().replace("}",
                ",\"result_revision\":2,\"coins_delta\":10.00,\"coins_total\":50,\"life_delta\":\"plus-one\"}");
        String message = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTED, "1", payload);

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(rectifications);
    }

    @Test
    @DisplayName("Should skip adjustment message when coins_delta is not a number")
    void shouldSkipWhenCoinsDeltaNotANumber() {
        String payload = confirmationPayload().replace("}",
                ",\"result_revision\":2,\"coins_delta\":\"invalid\",\"coins_total\":50}");
        String message = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_ADJUSTED, "1", payload);

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(rectifications);
    }

    @Test
    @DisplayName("Should skip rejection message when invalid_fields is not an array")
    void shouldSkipWhenInvalidFieldsNotAnArray() {
        String payload = "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"reason\":\"INVALID_PAYLOAD\",\"invalid_fields\":\"not-an-array\"}";
        String message = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", payload);

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(recorder);
    }

    @Test
    @DisplayName("Should record rejection with null invalid_fields when field is absent")
    void shouldRecordRejectionWithNullInvalidFieldsWhenAbsent() {
        String payload = "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"reason\":\"INVALID_REASON\"}";
        String message = envelope(AccountingRejectionListener.ACCOUNTING_PRODUCER,
                AccountingRejectionListener.LIQUIDATION_REJECTED, "1", payload);

        listener.onMessage(message);

        verify(recorder).record(
                eq(EVENT_ID),
                eq(CLOSURE_ID),
                eq(ATTEMPT_ID),
                eq(STUDENT_ID),
                eq(COURSE_ID),
                eq("INVALID_REASON"),
                isNull());
    }

    private static String confirmationPayload() {
        return "{\"correlation_id\":\"" + CLOSURE_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"attempt_id\":\"" + ATTEMPT_ID + "\"}";
    }

    private static String envelope(String producer, String type, String version, String payload) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"producer\":\"" + producer
                + "\",\"event_type\":\"" + type + "\",\"event_version\":" + version
                + ",\"payload\":" + payload + "}";
    }
}

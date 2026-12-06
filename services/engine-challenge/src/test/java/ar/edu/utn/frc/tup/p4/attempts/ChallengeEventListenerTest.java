package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventProducers;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

/** Contract checks for the isolated incoming event adapter. */
@ExtendWith(MockitoExtension.class)
class ChallengeEventListenerTest {
    private static final UUID EVENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID ATTEMPT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CHALLENGE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T12:00:00Z");
    /** Tema 05 producer after its move to the platform naming (#295). */
    private static final String NEW_PRACTICAL = "tema-05-practical-challenge-service";
    /** Tema 04 producer after its move to the platform naming (#295). */
    private static final String NEW_THEORETICAL = "tema-04-theoretical-challenge-service";

    @Mock
    private ContentConfirmation content;
    @Mock
    private ChallengeLifecycle lifecycle;
    @Mock
    private AttemptFactTransitions transitions;
    @Mock
    private AttemptGradeRectification rectifications;
    @Mock
    private PracticalAttemptFactReader practical;
    @Mock
    private TheoreticalAttemptFactReader theoretical;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private ChallengeEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new ChallengeEventListener(
                envelopes(), content, lifecycle, transitions, practical, theoretical, meters);
        listener.setRectifications(rectifications);
    }

    private double skipped(String reason) {
        return meters.counter("challenge.events.skipped", "reason", reason).count();
    }

    @Test
    void originalPracticalMinimumConstraintIsPassedWithoutChangingItsHighScore() {
        listener.onMessage(envelope(NEW_PRACTICAL, AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":94.90,\"required_minimums_met\":false}"));
        var fact = ArgumentCaptor.forClass(CorrectionFact.class);
        verify(transitions).correctAttempt(eq(EVENT_ID), eq(ATTEMPT_ID), fact.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(fact.getValue().quality()).isEqualByComparingTo("94.90");
        assertThat(fact.getValue().requiredMinimumsMet()).isFalse();
    }

    @Test
    void malformedMinimumConstraintsAreRejectedInsteadOfBeingSilentlyIgnored() {
        for (String value : List.of("null", "\"false\"", "0", "1", "[]", "{}")) {
            assertThatThrownBy(() -> listener.onMessage(envelope(NEW_PRACTICAL, AttemptFactTransitions.CORRECTED, "1",
                    "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":94.90,\"required_minimums_met\":" + value + "}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        }
        verifyNoInteractions(transitions);
        assertThat(skipped("invalid-argument")).isEqualTo(6);
    }

    @Test
    void skippedEventsAreCountedByReason() {
        assertThatThrownBy(() -> listener.onMessage("not-json"))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        doThrow(new AttemptNotFoundException(ATTEMPT_ID)).when(transitions)
                .correctAttempt(EVENT_ID, ATTEMPT_ID,
                        new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"not-a-uuid\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        doThrow(new IllegalStateException("Attempt is not open for submission")).when(transitions)
                .correctAttempt(EVENT_ID, ATTEMPT_ID,
                        new CorrectionFact("MANUAL_PENDING", null), ChallengeType.THEORETICAL);
        assertThatThrownBy(() -> listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"MANUAL_PENDING\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        assertThat(skipped("malformed-json")).isEqualTo(1);
        assertThat(skipped("attempt-not-found")).isEqualTo(1);
        assertThat(skipped("invalid-argument")).isEqualTo(1);
        assertThat(skipped("permanent-state")).isEqualTo(1);
        assertThat(skipped("challenge-not-found")).isZero();
    }

    @Test
    void processedAndIgnoredEventsAreNotCountedAsSkipped() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}"));
        listener.onMessage(envelope("another-service", "ATTEMPT_FINALIZED", "1", "{}"));

        assertThat(meters.getMeters()).allSatisfy(meter ->
                assertThat(((Counter) meter).count()).isZero());
    }

    @Test
    void malformedAndUnownedMessagesAreAcknowledgedWithoutDispatch() {
        assertThatThrownBy(() -> listener.onMessage("not-json"))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        listener.onMessage(envelope("another-service", "ATTEMPT_FINALIZED", "1", "{}"));
        listener.onMessage(envelope("practical-challenge-service", "UNRELATED", "9", "{}"));

        verifyNoInteractions(content, transitions, practical, theoretical);
    }

    @Test
    void recognizedUnsupportedVersionFailsBeforePayloadHandling() {
        assertThatThrownBy(() -> listener.onMessage(envelope(
                "practical-challenge-service", AttemptFactTransitions.FINALIZED, "2", "{}")))
                .isInstanceOf(UnprocessableChallengeEventException.class)
                .hasMessage("Unsupported practical event version");
        verifyNoInteractions(content, transitions, practical, theoretical);
    }

    @Test
    void rejectsNonIntegerEventVersionsBeforePayloadHandling() {
        for (String version : List.of("\"1\"", "1.5", "null")) {
            assertThatThrownBy(() -> listener.onMessage(envelope(
                            "practical-challenge-service", AttemptFactTransitions.FINALIZED, version, "{}")))
                    .isInstanceOf(UnprocessableChallengeEventException.class);
        }

        verifyNoInteractions(content, transitions, practical, theoretical);
    }

    @Test
    void practicalFinalizationUsesItsRequiredAuthoritativeRead() {
        when(practical.submittedAt(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(SUBMITTED_AT);

        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verify(transitions).applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
    }

    /** Verifies that practical ATTEMPT_FINALIZED events do not trigger transitions
     * when the remote fact reader throws a transport error, unconfirmed state error,
     * or returns null, ensuring the attempt can be reconciled later.
     */
    @Test
    @DisplayName("Practical finalization defers without dispatching transitions when remote read throws or returns null")
    void practicalFinalizationDefersWhenAuthoritativeReadThrowsOrReturnsNull() {
        when(practical.submittedAt(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new RestClientException("503 Service Unavailable"))
                .thenThrow(new IllegalStateException("Tema 05 has not finalized this attempt"))
                .thenReturn(null);

        // 1. RestClientException
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));
        // 2. IllegalStateException
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));
        // 3. null returned
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(transitions);
    }

    /** Verifies that practical ATTEMPT_FINALIZED events consume the submittedAt
     * instant directly from the event payload when present, avoiding an HTTP call.
     */
    @Test
    @DisplayName("Practical finalization uses the payload submission instant without remote query when present")
    void practicalFinalizationUsesPayloadSubmissionInstantWhenPresent() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"submitted_at\":\"" + SUBMITTED_AT + "\"}"));

        verify(transitions).applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        verifyNoInteractions(practical);
    }

    @Test
    void practicalCorrectionPreservesItsStatusAndDecimalQuality() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);
    }

    @Test
    void practicalCorrectionCarriesItsCorrectionReference() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25,"
                        + "\"correction_id\":\"corr-42\"}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("83.25"), "corr-42"), ChallengeType.PRACTICAL);
    }

    @Test
    void practicalCorrectionWithANullReferenceCarriesNone() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":70,"
                        + "\"correction_id\":null}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("70"), null), ChallengeType.PRACTICAL);
    }

    @Test
    void theNewPracticalProducerAlsoCarriesTheReference() {
        listener.onMessage(envelope(NEW_PRACTICAL, AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"NO_COMPILE\",\"quality\":null,"
                        + "\"correction_id\":\"corr-43\"}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("NO_COMPILE", null, "corr-43"), ChallengeType.PRACTICAL);
    }

    @Test
    void practicalUngradedCorrectionsCarryExplicitNullQuality() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"NO_COMPILE\",\"quality\":null}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("NO_COMPILE", null), ChallengeType.PRACTICAL);

        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"ERROR\",\"quality\":null}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("ERROR", null), ChallengeType.PRACTICAL);
    }

    @Test
    void theoreticalFinalizationDefersWhenTheAuthoritativeReadIsEmptyOrUnavailable() {
        when(theoretical.findSubmission(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.empty())
                .thenThrow(new RestClientException("unavailable"))
                .thenThrow(new ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException(
                        "THEORETICAL_ERROR", org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "remote error"))
                .thenThrow(new IllegalStateException("corrupted payload"));

        // 1. empty
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));
        // 2. RestClientException
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));
        // 3. TheoreticalAttemptProvisioningException
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));
        // 4. IllegalStateException
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(transitions);
    }

    @Test
    void theoreticalFinalizationAppliesTransitionWhenAuthoritativeReadSucceeds() {
        when(theoretical.findSubmission(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(SUBMITTED_AT));

        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verify(transitions).applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.THEORETICAL);
    }

    @Test
    void theoreticalCorrectionPreservesItsStatusAndDecimalQuality() {
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":95.5}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("95.5")), ChallengeType.THEORETICAL);
    }

    @Test
    void practicalContentEventIgnoresContentIdAndTimestamp() {
        String message = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"PRACTICAL_CONTENT_PERSISTED\","
                + "\"event_version\":1,\"timestamp\":\"2026-09-26T12:00:00Z\","
                + "\"producer\":\"practical-challenge-service\","
                + "\"payload\":{\"challenge_id\":\"" + CHALLENGE_ID + "\",\"content_id\":\"abc123def456\"}}";

        listener.onMessage(message);

        verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
        verify(lifecycle).publishConfirmedDraft(CHALLENGE_ID);
        verifyNoInteractions(transitions, practical, theoretical);
    }

    @Test
    void contentEventUsesTheNewReceiptOwner() {
        listener.onMessage(envelope("theoretical-challenge-service", "THEORETICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));

        verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.THEORETICAL);
        verify(lifecycle).publishConfirmedDraft(CHALLENGE_ID);
        verifyNoInteractions(transitions, practical, theoretical);
    }

    @Test
    void anEventAboutAnotherOrganizationsRowHasNoEffect() {
        ChallengeRepository challenges = Mockito.mock(ChallengeRepository.class);
        AttemptRepository attempts = Mockito.mock(AttemptRepository.class);
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(CHALLENGE_ID).organizationId(TestOrganizations.OTHER).build()));
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                AttemptEntity.builder().id(ATTEMPT_ID).organizationId(TestOrganizations.OTHER).build()));
        EventOrganizationGuard guard = new EventOrganizationGuard(challenges, attempts);
        ChallengeEventListener guarded = new ChallengeEventListener(
                envelopes(guard), content, lifecycle, transitions, practical, theoretical, meters);

        assertThatThrownBy(() -> guarded.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThatThrownBy(() -> guarded.onMessage(envelope("practical-challenge-service",
                "PRACTICAL_CONTENT_PERSISTED", "1", "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(content, lifecycle, transitions, practical, theoretical);
        assertThat(skipped("invalid-argument")).isEqualTo(1);
    }

    @Test
    void malformedAttemptUuidIsAcknowledgedButPermanentContentFailureIsParked() {
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"not-a-uuid\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        doThrow(new ChallengeNotFoundException(CHALLENGE_ID)).when(content)
                .record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
        assertThatThrownBy(() -> listener.onMessage(envelope(
                "practical-challenge-service", "PRACTICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class)
                .hasCauseInstanceOf(ChallengeNotFoundException.class);

        verifyNoInteractions(lifecycle, transitions, practical, theoretical);
    }

    @Test
    void missingAttemptIdentityRetainsTheLegacyJacksonFailure() {
        assertThatThrownBy(() -> listener.onMessage(envelope(
                "practical-challenge-service", AttemptFactTransitions.FINALIZED, "1", "{}")))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("MissingNode");
    }

    @Test
    void stateConflictsRemainRetryable() {
        doThrow(new IllegalStateException("not awaiting correction")).when(transitions)
                .correctAttempt(EVENT_ID, ATTEMPT_ID,
                        new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);

        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service",
                AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("not awaiting correction");
    }

    /** Verifies permanent state violations are logged and skipped.
     * Prevents endless retries into DLT for deterministic errors.
     */
    @Test
    @DisplayName("Permanent IllegalStateExceptions are acknowledged and skipped with warning log")
    void permanentIllegalStateExceptionsAreAcknowledgedAndSkipped() {
        List<String> permanentReasons = List.of(
                "Attempt is not open for submission",
                "Practical event ID reused with different content",
                "Attempt is not awaiting its first practical correction",
                "Practical attempt already has an academic result",
                "Practical event ID reused with a different minimum constraint",
                "Original correction minimum constraint cannot be replaced",
                "The original academic version is unavailable"
        );

        for (String reason : permanentReasons) {
            doThrow(new IllegalStateException(reason)).when(transitions)
                    .correctAttempt(EVENT_ID, ATTEMPT_ID,
                            new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);

            assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service",
                    AttemptFactTransitions.CORRECTED, "1",
                    "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        }
    }

    /** Verifies transient state conflicts rethrow to trigger Kafka retry.
     * Preserves retry and eventual DLT parking for concurrent races.
     */
    @Test
    @DisplayName("Transient IllegalStateExceptions remain retryable through Kafka listener")
    void transientIllegalStateExceptionsRemainRetryable() {
        List<String> transientReasons = List.of(
                "Multiple uncorrelated corrections require reconciliation",
                "A correction without a run ID cannot supersede a pending correction"
        );

        for (String reason : transientReasons) {
            doThrow(new IllegalStateException(reason)).when(transitions)
                    .correctAttempt(EVENT_ID, ATTEMPT_ID,
                            new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);

            assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service",
                    AttemptFactTransitions.CORRECTED, "1",
                    "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(reason);
        }
    }

    @Test
    void invalidCorrectionQualityIsAcknowledged() {
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":\"83\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(transitions, practical, theoretical);
    }

    @Test
    void theoreticalCorrectionHandlesMissingAndNullQualityFields() {
        // Quality como nodo null explícito
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"MANUAL_PENDING\",\"quality\":null}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("MANUAL_PENDING", null), ChallengeType.THEORETICAL);

        // Quality ausente en el payload
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"EVALUATING\"}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("EVALUATING", null), ChallengeType.THEORETICAL);
    }

    @Test
    void unsupportedEventVersionThrowsUnprocessableChallengeEvent() {
        assertThatThrownBy(() -> listener.onMessage(envelope(
                "theoretical-challenge-service", AttemptFactTransitions.CORRECTED, "2",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":100}")))
                .isInstanceOf(UnprocessableChallengeEventException.class)
                .hasMessage("Unsupported practical event version");
    }

    @Test
    void anUnknownChallengeIsSkippedAsPermanentlyUnprocessable() {
        doThrow(new ChallengeNotFoundException(CHALLENGE_ID)).when(transitions)
                .applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);

        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"submitted_at\":\"" + SUBMITTED_AT + "\"}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        assertThat(skipped("challenge-not-found")).isEqualTo(1);
        assertThat(skipped("attempt-not-found")).isZero();
    }

    @Test
    void anUnparseablePayloadTimestampFallsBackToTheAuthoritativeRead() {
        when(practical.submittedAt(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(SUBMITTED_AT);

        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"submitted_at\":\"not-a-timestamp\"}"));

        verify(transitions).applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        assertThat(skipped("invalid-argument")).isZero();
    }

    @Test
    void aStateFailureWithoutAMessageIsRetriedInsteadOfBeingSkipped() {
        doThrow(new IllegalStateException()).when(transitions)
                .correctAttempt(EVENT_ID, ATTEMPT_ID,
                        new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);

        assertThatThrownBy(() -> listener.onMessage(envelope(
                        "practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                        "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(meters.getMeters()).allSatisfy(meter ->
                assertThat(((Counter) meter).count()).isZero());
    }

    // --- Producer names during the tema-XX rename (#295) ----------------------------------------

    @Test
    void theNewPracticalProducerConfirmsPracticalContentAndPublishesTheDraft() {
        listener.onMessage(envelope(NEW_PRACTICAL, "PRACTICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));

        verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
        verify(lifecycle).publishConfirmedDraft(CHALLENGE_ID);
    }

    @Test
    void theNewPracticalProducerFinalizesAsPracticalNotTheoretical() {
        when(practical.submittedAt(ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(SUBMITTED_AT);

        listener.onMessage(envelope(NEW_PRACTICAL, AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verify(transitions).applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        verifyNoInteractions(theoretical);
    }

    @Test
    void theNewPracticalProducerCorrectsAsPractical() {
        listener.onMessage(envelope(NEW_PRACTICAL, AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":91.5}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("91.5")), ChallengeType.PRACTICAL);
    }

    @Test
    void theNewTheoreticalProducerConfirmsTheoreticalContent() {
        listener.onMessage(envelope(NEW_THEORETICAL, "THEORETICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));

        verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.THEORETICAL);
    }

    @Test
    void theNewTheoreticalProducerCorrectsAsTheoretical() {
        listener.onMessage(envelope(NEW_THEORETICAL, AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"MANUAL_PENDING\"}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("MANUAL_PENDING", null), ChallengeType.THEORETICAL);
    }

    @Test
    void theCurrentPracticalNameKeepsConfirmingContentDuringTheTransition() {
        listener.onMessage(envelope("practical-challenge-service", "PRACTICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));

        verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
    }

    @Test
    void theCurrentTheoreticalNameKeepsConfirmingContentDuringTheTransition() {
        listener.onMessage(envelope("theoretical-challenge-service", "THEORETICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));

        verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.THEORETICAL);
    }

    @Test
    void aContentEventOfTheOtherOwnerIsIgnored() {
        listener.onMessage(envelope(NEW_THEORETICAL, "PRACTICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));
        listener.onMessage(envelope(NEW_PRACTICAL, "THEORETICAL_CONTENT_PERSISTED", "1",
                "{\"challenge_id\":\"" + CHALLENGE_ID + "\"}"));

        verifyNoInteractions(content, lifecycle, transitions);
    }

    @Test
    void anUnlistedTema05NameIsSkippedVisiblyWithoutDispatch() {
        listener.onMessage(envelope("tema-05-practical-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(skipped("unlisted-producer")).isEqualTo(1);
    }

    @Test
    void anUnlistedTema04NameIsSkippedVisiblyWithoutDispatch() {
        listener.onMessage(envelope("tema-04-theory-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\"}"));

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(skipped("unlisted-producer")).isEqualTo(1);
    }

    @Test
    void theThemeSpellingOfAContentTeamIsAlsoReported() {
        listener.onMessage(envelope("theme-05-practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(transitions);
        assertThat(skipped("unlisted-producer")).isEqualTo(1);
    }

    @Test
    void aNameThatOnlyStartsLikeAnAcceptedOneIsNotAccepted() {
        listener.onMessage(envelope(NEW_PRACTICAL + "-v2", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(transitions, practical);
        assertThat(skipped("unlisted-producer")).isEqualTo(1);
    }

    @Test
    void producerNamesAreCaseSensitive() {
        listener.onMessage(envelope(NEW_PRACTICAL.toUpperCase(Locale.ROOT),
                AttemptFactTransitions.FINALIZED, "1", "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(transitions, practical);
    }

    @Test
    void theEngineOwnEventsAreIgnoredSilently() {
        listener.onMessage(envelope("tema-03-challenges-service", "CHALLENGE_COMPLETED", "1", "{}"));

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(meters.getMeters()).isEmpty();
    }

    @Test
    void anEnvelopeWithoutProducerIsIgnoredSilently() {
        listener.onMessage("{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"ATTEMPT_FINALIZED\","
                + "\"event_version\":1,\"payload\":{\"attempt_id\":\"" + ATTEMPT_ID + "\"}}");

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(meters.getMeters()).isEmpty();
    }

    @Test
    void anUnlistedContentEnvelopeWithoutEventIdIsStillReported() {
        listener.onMessage("{\"producer\":\"tema-05-other-service\",\"event_type\":\"ATTEMPT_FINALIZED\"}");

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(skipped("unlisted-producer")).isEqualTo(1);
    }

    @Test
    void anEnvelopeWithANullProducerIsIgnoredSilently() {
        listener.onMessage("{\"event_id\":\"" + EVENT_ID + "\",\"producer\":null,"
                + "\"event_type\":\"ATTEMPT_FINALIZED\",\"event_version\":1,\"payload\":{}}");

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(meters.getMeters()).isEmpty();
    }

    @Test
    void aForeignEnvelopeWithoutEventTypeIsIgnoredSilently() {
        listener.onMessage("{\"event_id\":\"" + EVENT_ID + "\",\"producer\":\"another-service\","
                + "\"event_version\":1,\"payload\":{}}");

        verifyNoInteractions(content, transitions, practical, theoretical);
        assertThat(meters.getMeters()).isEmpty();
    }

    @Test
    void aDeploymentThatDropsTheOldNameRejectsIt() {
        ChallengeEventListener contracted = new ChallengeEventListener(
                new ChallengeEventEnvelopes(new ObjectMapper(),
                        ChallengeEventProducers.of(List.of(NEW_PRACTICAL), List.of(NEW_THEORETICAL)),
                        Mockito.mock(EventOrganizationGuard.class)),
                content, lifecycle, transitions, practical, theoretical, meters);

        contracted.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.FINALIZED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\"}"));

        verifyNoInteractions(transitions, practical);
    }

    @Test
    void anUnsupportedVersionOfTheNewNameStillFailsBeforeDispatch() {
        assertThatThrownBy(() -> listener.onMessage(envelope(
                NEW_PRACTICAL, AttemptFactTransitions.FINALIZED, "2", "{}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        verifyNoInteractions(content, transitions, practical, theoretical);
    }

    @Test
    void weightedCriteriaReplaceTheReportedQuality() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":80,"
                        + "\"criteria\":["
                        + "{\"criterion_id\":\"functional_correctness\",\"label\":\"Funciona\","
                        + "\"weight\":70.00,\"score\":90},"
                        + "{\"criterion_id\":\"code_quality\",\"label\":\"Calidad\","
                        + "\"weight\":30.00,\"score\":65}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED",
                new BigDecimal("82.50"), null, List.of(
                        new CriterionScore("functional_correctness", "Funciona",
                                new BigDecimal("70.00"), new BigDecimal("90")),
                        new CriterionScore("code_quality", "Calidad",
                                new BigDecimal("30.00"), new BigDecimal("65")))), ChallengeType.PRACTICAL);
    }

    @Test
    void criteriaKeepTheExactReportedDecimals() {
        // The default tree reads these weights as doubles and their sum stops being exactly 100.
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":16.67,"
                        + "\"criteria\":["
                        + "{\"criterion_id\":\"first\",\"weight\":33.33333333333333333,\"score\":10},"
                        + "{\"criterion_id\":\"second\",\"weight\":66.66666666666666667,\"score\":20}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED",
                new BigDecimal("16.67"), null, List.of(
                        new CriterionScore("first", null,
                                new BigDecimal("33.33333333333333333"), new BigDecimal("10")),
                        new CriterionScore("second", null,
                                new BigDecimal("66.66666666666666667"), new BigDecimal("20")))),
                ChallengeType.PRACTICAL);
    }

    @Test
    void absentNullOrEmptyCriteriaKeepTheReportedQuality() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25}"));
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25,"
                        + "\"criteria\":null}"));
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":83.25,"
                        + "\"criteria\":[]}"));

        verify(transitions, times(3)).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("83.25")), ChallengeType.PRACTICAL);
    }

    @Test
    void malformedCriteriaAreRejectedAsPermanent() {
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":70,\"score\":101}");
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":0,\"score\":50}");
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":90,\"score\":50}");
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":50,\"score\":50},"
                + "{\"criterion_id\":\"a\",\"weight\":50,\"score\":50}");

        assertThat(skipped("invalid-argument")).isEqualTo(4);
        verifyNoInteractions(transitions);
    }

    @Test
    void anInvalidReportedGradeRejectsEvenWithValidCriteria() {
        rejectedGrade("101");
        rejectedGrade("83.123");

        assertThat(skipped("invalid-argument")).isEqualTo(2);
        verifyNoInteractions(transitions);
    }

    @Test
    void criteriaNeverSupplyTheRequiredReportedGrade() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":null,"
                        + "\"criteria\":[{\"criterion_id\":\"only\",\"weight\":100,\"score\":77}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED", null, null,
                List.of(new CriterionScore("only", null, new BigDecimal("100"), new BigDecimal("77")))),
                ChallengeType.PRACTICAL);
    }

    @Test
    void theoreticalCorrectionsIgnoreCriteria() {
        listener.onMessage(envelope("theoretical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":90,"
                        + "\"criteria\":[{\"criterion_id\":\"only\",\"weight\":100,\"score\":77}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID,
                new CorrectionFact("COMPLETED", new BigDecimal("90")), ChallengeType.THEORETICAL);
    }

    @Test
    void publishedCriterionDetailTravelsWithTheCorrection() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":82.50,"
                        + "\"criteria\":["
                        + "{\"criterion_id\":\"manual_review\",\"label\":\"Revision manual\","
                        + "\"description\":\"Revision del profesor.\",\"source\":\"NON_DETERMINISTIC\","
                        + "\"weight\":30.00,\"effective_weight\":0,\"not_applicable\":true,"
                        + "\"score\":0},"
                        + "{\"criterion_id\":\"functional_correctness\",\"label\":\"Funciona\","
                        + "\"description\":\"Pruebas automaticas de tu codigo.\",\"source\":\"DETERMINISTIC\","
                        + "\"weight\":70.00,\"effective_weight\":100,\"not_applicable\":false,"
                        + "\"minimum\":60,\"minimum_met\":true,\"score\":82.50,"
                        + "\"feedback\":\"7 de 14 casos fallan.\"}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED",
                new BigDecimal("82.50"), null, List.of(
                        new CriterionScore("manual_review", "Revision manual", new BigDecimal("30.00"),
                                new BigDecimal("0"), "Revision del profesor.", CriterionSource.NON_DETERMINISTIC,
                                new BigDecimal("0"), true, null, null, null, null, null),
                        new CriterionScore("functional_correctness", "Funciona", new BigDecimal("70.00"),
                                new BigDecimal("82.50"), "Pruebas automaticas de tu codigo.",
                                CriterionSource.DETERMINISTIC, new BigDecimal("100"), false,
                                new BigDecimal("60"), Boolean.TRUE, "7 de 14 casos fallan.", null, null))),
                ChallengeType.PRACTICAL);
    }

    @Test
    void aNotApplicableCriterionMayOmitItsScore() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":85,"
                        + "\"criteria\":["
                        + "{\"criterion_id\":\"functional_correctness\",\"weight\":50,"
                        + "\"effective_weight\":62.5,\"not_applicable\":false,\"score\":100},"
                        + "{\"criterion_id\":\"ai_review\",\"weight\":30,\"effective_weight\":37.5,"
                        + "\"not_applicable\":false,\"score\":60},"
                        + "{\"criterion_id\":\"no_dead_code\",\"weight\":20,\"effective_weight\":0,"
                        + "\"not_applicable\":true,\"score\":null}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED",
                new BigDecimal("85.00"), null, List.of(
                        new CriterionScore("functional_correctness", null, new BigDecimal("50"),
                                new BigDecimal("100"), null, null, new BigDecimal("62.5"), false,
                                null, null, null, null, null),
                        new CriterionScore("ai_review", null, new BigDecimal("30"),
                                new BigDecimal("60"), null, null, new BigDecimal("37.5"), false,
                                null, null, null, null, null),
                        new CriterionScore("no_dead_code", null, new BigDecimal("20"),
                                new BigDecimal("0"), null, null, new BigDecimal("0"), true,
                                null, null, null, null, null))),
                ChallengeType.PRACTICAL);
    }

    @Test
    void aMalformedCriterionDetailRejectsTheCorrection() {
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":100,\"score\":50,\"minimum_met\":\"yes\"}");
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":100,\"score\":50,\"effective_weight\":\"high\"}");
        // A missing score is still rejected when the criterion is part of the grade.
        rejectedCriteria("{\"criterion_id\":\"a\",\"weight\":100,\"score\":null}");

        assertThat(skipped("invalid-argument")).isEqualTo(3);
        verifyNoInteractions(transitions);
    }

    @Test
    void anUnknownCriterionSourceLeavesTheSourceEmptyWithoutTouchingTheGrade() {
        listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":77,"
                        + "\"criteria\":[{\"criterion_id\":\"only\",\"weight\":100,\"score\":77,"
                        + "\"source\":\"FUTURE_CHECKER\"}]}"));

        verify(transitions).correctAttempt(EVENT_ID, ATTEMPT_ID, new CorrectionFact("COMPLETED",
                new BigDecimal("77.00"), null, List.of(
                        new CriterionScore("only", null, new BigDecimal("100"), new BigDecimal("77"), null, null,
                                null, false, null, null, null, null, null))),
                ChallengeType.PRACTICAL);
    }

    private void rejectedCriteria(String criteria) {
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":80,"
                        + "\"criteria\":[" + criteria + "]}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
    }

    private void rejectedGrade(String quality) {
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service", AttemptFactTransitions.CORRECTED, "1",
                "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"COMPLETED\",\"quality\":" + quality
                        + ",\"criteria\":[{\"criterion_id\":\"only\",\"weight\":100,\"score\":77}]}")))
                .isInstanceOf(UnprocessableChallengeEventException.class);
    }

    private static ChallengeEventEnvelopes envelopes() {
        return envelopes(Mockito.mock(EventOrganizationGuard.class));
    }

    private static ChallengeEventEnvelopes envelopes(EventOrganizationGuard guard) {
        return new ChallengeEventEnvelopes(new ObjectMapper(), ChallengeEventProducers.of(
                List.of(ChallengeEventEnvelopes.DEFAULT_PRACTICAL.split(",")),
                List.of(ChallengeEventEnvelopes.DEFAULT_THEORETICAL.split(","))), guard);
    }

    @Test
    void theoreticalGradeRectificationIsTranslatedWithItsAudit() {
        listener.onMessage(envelope("theoretical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.THEORETICAL));
        assertThat(fact.getValue().previousQuality()).isEqualByComparingTo("60");
        assertThat(fact.getValue().quality()).isEqualByComparingTo("80.5");
        assertThat(fact.getValue()).extracting(GradeRectificationFact::attemptId, GradeRectificationFact::gradeRevision,
                GradeRectificationFact::auditId, GradeRectificationFact::reason,
                GradeRectificationFact::performedByUserId, GradeRectificationFact::rectifiedAt)
                .containsExactly(ATTEMPT_ID, 2, "21ad286b-2adc-4e32-931a-df5572b664c7", "Se contemplo el punto 3",
                        "42", Instant.parse("2026-10-19T15:10:00Z"));
    }

    @Test
    void practicalGradeRectificationIgnoresTheCorrectionFields() {
        listener.onMessage(envelope("practical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"correction_id\":\"run-2\","
                        + "\"previous_correction_id\":\"run-1\",\"regrade_snapshot_sha\":\"abc\",")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(fact.getValue().quality()).isEqualByComparingTo("80.5");
        assertThat(fact.getValue().minimumsWaived()).isFalse();
    }

    @Test
    void practicalGradeRectificationCarriesTheMinimumsWaiver() {
        listener.onMessage(envelope("practical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"minimums_waived\":true,")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(fact.getValue().minimumsWaived()).isTrue();
    }

    @Test
    void aMalformedMinimumsWaiverGoesToTheDeadLetterTopic() {
        assertThatThrownBy(() -> listener.onMessage(envelope("practical-challenge-service",
                AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"minimums_waived\":\"true\","))))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(rectifications);
    }

    @Test
    void gradeRectificationWithoutRevisionGoesToTheDeadLetterTopic() {
        assertThatThrownBy(() -> listener.onMessage(envelope("theoretical-challenge-service",
                AttemptGradeRectification.RECTIFIED, "1", rectificationPayload(""))))
                .isInstanceOf(UnprocessableChallengeEventException.class);

        verifyNoInteractions(rectifications);
        assertThat(skipped("invalid-argument")).isZero();
    }

    @Test
    void gradeRectificationRejectedByTheUseCaseGoesToTheDeadLetterTopic() {
        when(rectifications.apply(eq(EVENT_ID), any(), eq(ChallengeType.THEORETICAL)))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        assertThatThrownBy(() -> listener.onMessage(envelope("theoretical-challenge-service",
                AttemptGradeRectification.RECTIFIED, "1", rectificationPayload("\"grade_revision\":2,"))))
                .isInstanceOf(UnprocessableChallengeEventException.class);
        assertThat(skipped("attempt-not-found")).isZero();
    }

    @Test
    void practicalGradeRectificationCarriesCriteriaAndRequiredMinimumsMet() {
        listener.onMessage(envelope("practical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"required_minimums_met\":true,"
                        + "\"criteria\":[{\"criterion_id\":\"c1\",\"weight\":100,\"score\":80.5,"
                        + "\"contribution\":80.5,\"source\":\"NON_DETERMINISTIC\"}],")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(fact.getValue().requiredMinimumsMet()).isTrue();
        assertThat(fact.getValue().criteriaValidationError()).isNull();
        assertThat(fact.getValue().criteria()).hasSize(1);
    }

    @Test
    void practicalGradeRectificationWithInvalidCriteriaShapeDelegatesToUseCaseInsteadOfDlt() {
        when(rectifications.apply(eq(EVENT_ID), any(), eq(ChallengeType.PRACTICAL)))
                .thenReturn(AttemptGradeRectification.CONFLICT);

        listener.onMessage(envelope("practical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"criteria\":[{\"criterion_id\":\"c1\","
                        + "\"weight\":100,\"score\":120,\"contribution\":120}],")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(fact.getValue().criteriaValidationError()).contains("range");
        assertThat(fact.getValue().criteria()).isNull();
    }

    @Test
    void practicalGradeRectificationWithNotApplicableAndNullScoreProducesDurableConflictWithoutDlt() {
        when(rectifications.apply(eq(EVENT_ID), any(), eq(ChallengeType.PRACTICAL)))
                .thenReturn(AttemptGradeRectification.CONFLICT);

        listener.onMessage(envelope("practical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"criteria\":[{\"criterion_id\":\"c1\","
                        + "\"not_applicable\":true,\"weight\":100,\"score\":null,\"contribution\":0}],")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(fact.getValue().criteriaValidationError()).contains("score");
        assertThat(fact.getValue().criteria()).isNull();
    }

    @Test
    void theoreticalGradeRectificationIgnoresMalformedNewFields() {
        listener.onMessage(envelope("theoretical-challenge-service", AttemptGradeRectification.RECTIFIED, "1",
                rectificationPayload("\"grade_revision\":2,\"required_minimums_met\":\"invalid\","
                        + "\"criteria\":\"not-an-array\",")));

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        verify(rectifications).apply(eq(EVENT_ID), fact.capture(), eq(ChallengeType.THEORETICAL));
        assertThat(fact.getValue().criteria()).isNull();
        assertThat(fact.getValue().requiredMinimumsMet()).isNull();
        assertThat(fact.getValue().criteriaValidationError()).isNull();
    }

    private String rectificationPayload(String revision) {
        return "{\"attempt_id\":\"" + ATTEMPT_ID + "\"," + revision
                + "\"previous_quality\":60.00,\"quality\":80.50,"
                + "\"audit_id\":\"21ad286b-2adc-4e32-931a-df5572b664c7\",\"reason\":\"Se contemplo el punto 3\","
                + "\"performed_by_user_id\":\"42\",\"rectified_at\":\"2026-10-19T15:10:00Z\"}";
    }

    private String envelope(String producer, String type, String version, String payload) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"organization_id\":\""
                + TestOrganizations.TEST_ORGANIZATION_ID + "\",\"producer\":\"" + producer
                + "\",\"event_type\":\"" + type + "\",\"event_version\":" + version
                + ",\"payload\":" + payload + "}";
    }
}

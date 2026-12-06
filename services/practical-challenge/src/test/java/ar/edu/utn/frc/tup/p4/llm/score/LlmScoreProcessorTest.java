package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmCorrectionJpaRepository;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LlmScoreProcessorTest {

    private static final String EVENT_ID = "ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581";
    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String LEARNER_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String TRACEPARENT =
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Mock
    private AttemptJpaRepository attemptRepository;
    @Mock
    private LlmCorrectionJpaRepository correctionRepository;
    @Mock
    private ChallengeEngineScoreForwarder scoreForwarder;
    @Mock
    private LlmEffectiveResultReader effectiveResults;

    private LlmScoreProcessor processor;
    private AttemptEntity attempt;

    @BeforeEach
    void buildsTheProcessor() {
        processor = new LlmScoreProcessor(new ObjectMapper(), attemptRepository,
                correctionRepository, scoreForwarder, new LlmScorePayloadValidator(), effectiveResults,
                new LlmScoreEventParser(new ObjectMapper()));
        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .courseCohortId(COHORT_ID)
                .studentId(LEARNER_ID)
                .build();
    }

    @Test
    void storesAndForwardsACalculatedScore() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID))
                .thenReturn(Optional.empty());

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        assertThat(correction.getValue().getAttempt()).isSameAs(attempt);
        assertThat(correction.getValue().getLlmCallId()).isEqualTo(EVENT_ID);
        assertThat(correction.getValue().getScore()).isEqualTo(87.0);
        assertThat(correction.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().score()).isEqualTo(87);
        assertThat(update.getValue().attemptId().toString()).isEqualTo(ATTEMPT_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"hypothesis", "comprensi\u00f3n", "1er_intento", "_context"})
    void storesAndForwardsAModularCustomScoreWithDynamicDimensions(String dimensionKey) throws Exception {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.empty());

        String modularCustom = envelope("SCORE_CALCULATED", "\"score\":82,"
                + "\"dimensions\":{\"" + dimensionKey + "\":85,\"verification\":78,\"technical_context\":80},"
                + "\"justifications\":{\"" + dimensionKey + "\":\"Identified the cause.\","
                + "\"verification\":\"Tested the change.\"},"
                + "\"evaluator\":{\"provider\":\"fake\",\"model\":\"fake-evaluator-v1\"},"
                + "\"rubric_kind\":\"MODULAR_CUSTOM\","
                + "\"rubric_version_id\":\"d13396e1-0643-4c8f-b895-e88743790ad7\"");

        assertThat(processor.process(record(modularCustom, "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        assertThat(correction.getValue().getScore()).isEqualTo(82.0);
        assertThat(correction.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
        assertThat(correction.getValue().getMessage()).contains("MODULAR_CUSTOM")
                .contains("technical_context");
        var storedPayload = new ObjectMapper().readTree(correction.getValue().getMessage());
        assertThat(storedPayload.path("dimensions").path(dimensionKey).asInt()).isEqualTo(85);
        assertThat(storedPayload.path("justifications").path(dimensionKey).asText()).isEqualTo("Identified the cause.");

        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().score()).isEqualTo(82);
    }

    @Test
    void aDisabledAttemptAcknowledgesAValidScoreWithoutWritingOrForwarding() {
        AttemptEntity disabled = AttemptEntity.builder().id(ATTEMPT_ID)
                .courseCohortId(COHORT_ID).studentId(LEARNER_ID).llmAllowed(false).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(disabled));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        verify(correctionRepository, never()).save(any());
        verify(effectiveResults, never()).find(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void aDisabledAttemptStillRejectsAnInvalidAttemptContext() {
        AttemptEntity disabled = AttemptEntity.builder().id(ATTEMPT_ID)
                .courseCohortId("10000000-0000-0000-0000-000000000001")
                .studentId(LEARNER_ID).llmAllowed(false).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> processor.process(record(calculated("87"), "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("course_cohort_id does not match the attempt");

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void acknowledgesADuplicateWithoutWritingOrForwardingAgain() {
        when(correctionRepository.existsByLlmCallId(EVENT_ID)).thenReturn(true);

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
        verify(attemptRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void ignoresOtherEventTypesOnTheSharedTopic() {
        assertThat(processor.process(record("{\"event_type\":\"ATTEMPT_CLOSED\"}", "ATTEMPT_CLOSED")))
                .isFalse();

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void storesADeferredResultAndForwardsItsRetryContext() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID))
                .thenReturn(Optional.empty());

        assertThat(processor.process(record(deferred(), "SCORE_DEFERRED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        assertThat(correction.getValue().getScore()).isNull();
        assertThat(correction.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.PENDING);
        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().score()).isNull();
        assertThat(update.getValue().eventType()).isEqualTo(LlmScoreProcessor.SCORE_DEFERRED);
    }

    @Test
    void anUnderReviewResultIsStoredNonTerminalAndForwardedWithoutAGrade() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThat(processor.process(record(underReview(), "SCORE_UNDER_REVIEW"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        assertThat(correction.getValue().getScore()).isNull();
        assertThat(correction.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.UNDER_REVIEW);
        assertThat(correction.getValue().getDisposition()).isEqualTo(LlmResultDisposition.APPLIED);
        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().eventType()).isEqualTo(LlmScoreProcessor.SCORE_UNDER_REVIEW);
        assertThat(update.getValue().score()).isNull();
    }

    @Test
    void aCalculatedResultReplacesAnUnderReviewOne() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .attempt(attempt).llmCallId("held").status(LlmCorrectionStatus.UNDER_REVIEW)
                .responseDatetime(Instant.parse("2026-09-27T11:00:00Z")).build()));

        assertThat(processor.process(record(calculated("92"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        assertThat(correction.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
        assertThat(correction.getValue().getDisposition()).isEqualTo(LlmResultDisposition.APPLIED);
        verify(scoreForwarder).forward(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DONE", "NOT_EVALUATED", "ERROR"})
    void anUnderReviewEventAfterATerminalResultIsOnlyHistory(String status) {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.valueOf(status)).responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.process(record(underReview(), "SCORE_UNDER_REVIEW"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.HISTORICAL);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void rejectsAnUnderReviewEventThatCarriesAGradeWithoutWriting() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        String body = envelope("SCORE_UNDER_REVIEW", "\"review_due_at\":\"2026-09-28T08:00:00Z\",\"score\":50");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> processor.process(record(body, "SCORE_UNDER_REVIEW")))
                .isInstanceOf(InvalidLlmEventException.class);
        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void completesAPreviouslyDeferredAttemptWithCalculatedScoreWithoutCreatingNewAttempt() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        LlmCorrectionEntity deferredCorrection = LlmCorrectionEntity.builder()
                .attempt(attempt)
                .llmCallId("deferred-event-id")
                .status(LlmCorrectionStatus.PENDING)
                .score(null)
                .responseDatetime(Instant.parse("2026-09-27T11:00:00Z"))
                .build();
        when(effectiveResults.find(ATTEMPT_ID))
                .thenReturn(Optional.of(deferredCorrection));

        assertThat(processor.process(record(calculated("92"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        assertThat(correction.getValue().getAttempt()).isSameAs(attempt);
        assertThat(correction.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
        assertThat(correction.getValue().getScore()).isEqualTo(92.0);

        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().score()).isEqualTo(92);
        assertThat(update.getValue().attemptId().toString()).isEqualTo(ATTEMPT_ID);
    }

    @Test
    void preservesLowConfidenceResultWithoutAlteringScore() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID))
                .thenReturn(Optional.empty());

        String lowConfidencePayload = envelope("SCORE_CALCULATED", "\"score\":65,"
                + "\"confidence\":\"LOW\","
                + "\"confidenceLevel\":\"LOW\","
                + "\"dimensions\":{\"autonomy\":60,\"clarity\":65,\"progression\":70,"
                + "\"compliance\":60,\"efficiency\":70},"
                + "\"evaluator\":{\"provider\":\"tema-07-llm\",\"model\":\"model-v1\"},"
                + "\"rubric_kind\":\"DEFAULT_INSTITUTIONAL\","
                + "\"rubric_version_id\":\"d13396e1-0643-4c8f-b895-e88743790ad7\"");

        assertThat(processor.process(record(lowConfidencePayload, "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> correction = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(correction.capture());
        LlmCorrectionEntity saved = correction.getValue();
        assertThat(saved.getAttempt()).isSameAs(attempt);
        assertThat(saved.getScore()).isEqualTo(65.0);
        assertThat(saved.getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
        assertThat(saved.getMessage()).contains("\"confidence\":\"LOW\"");
        assertThat(saved.getMessage()).contains("\"confidenceLevel\":\"LOW\"");

        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().score()).isEqualTo(65);
        assertThat(update.getValue().detailJson()).contains("\"confidence\":\"LOW\"");
    }

    @Test
    void preservesAnOlderEventButDoesNotOverwriteTheForwardedLatestScore() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        LlmCorrectionEntity newer = LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.DONE)
                .responseDatetime(Instant.parse("2026-09-27T13:00:00Z"))
                .build();
        when(effectiveResults.find(ATTEMPT_ID))
                .thenReturn(Optional.of(newer));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        verify(correctionRepository).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void rejectsFractionalScoresWithoutSideEffects() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThatThrownBy(() -> processor.process(record(calculated("87.5"), "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("score must be an integer from 0 to 100");

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void appliesTheScoreWhenTheOrganizationMatchesTheAttempt() {
        String organization = "00000000-0000-4000-8000-000000000001";
        AttemptEntity owned = AttemptEntity.builder().id(ATTEMPT_ID).courseCohortId(COHORT_ID)
                .studentId(LEARNER_ID).organizationId(java.util.UUID.fromString(organization)).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(owned));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.empty());
        LlmScoreRecord matching = new LlmScoreRecord(ATTEMPT_ID, EVENT_ID, "SCORE_CALCULATED", TRACEPARENT,
                "request-1", organization, calculated("87"));

        assertThat(processor.process(matching)).isTrue();

        verify(correctionRepository).save(any());
        verify(scoreForwarder).forward(any());
    }

    @Test
    void rejectsOrganizationThatDoesNotBelongToTheAttempt() {
        AttemptEntity owned = AttemptEntity.builder().id(ATTEMPT_ID).courseCohortId(COHORT_ID)
                .studentId(LEARNER_ID)
                .organizationId(java.util.UUID.fromString("00000000-0000-4000-8000-000000000001")).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(owned));
        LlmScoreRecord foreign = new LlmScoreRecord(ATTEMPT_ID, EVENT_ID, "SCORE_CALCULATED", TRACEPARENT,
                "request-1", "00000000-0000-4000-8000-000000000002", calculated("87"));

        assertThatThrownBy(() -> processor.process(foreign))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("organization_id does not match the attempt");

        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void rejectsScoreIdentityThatDoesNotBelongToTheAttempt() {
        AttemptEntity foreignContext = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .courseCohortId("10000000-0000-0000-0000-000000000001")
                .studentId(LEARNER_ID)
                .build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(foreignContext));

        assertThatThrownBy(() -> processor.process(record(calculated("87"), "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("course_cohort_id does not match the attempt");

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void rejectsMissingDimensionsAndUnsupportedDeferredReasons() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        String missingDimensions = envelope("SCORE_CALCULATED", "\"score\":87,"
                + "\"dimensions\":{},\"evaluator\":{\"provider\":\"fake\",\"model\":\"v1\"},"
                + "\"rubric_kind\":\"DEFAULT_INSTITUTIONAL\","
                + "\"rubric_version_id\":\"d13396e1-0643-4c8f-b895-e88743790ad7\"");
        String unsupportedReason = envelope("SCORE_DEFERRED", "\"reason\":\"provider unavailable\","
                + "\"retry_from\":\"2026-09-27T12:05:00Z\"");

        assertThatThrownBy(() -> processor.process(record(missingDimensions, "SCORE_CALCULATED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("dimensions must contain at least one dimension");
        assertThatThrownBy(() -> processor.process(record(unsupportedReason, "SCORE_DEFERRED")))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("reason is not supported");
    }

    @Test
    void rejectsMismatchedKafkaMetadataBeforeWriting() {
        LlmScoreRecord mismatched = new LlmScoreRecord("another-attempt", EVENT_ID,
                "SCORE_CALCULATED", TRACEPARENT, "request-1", null, calculated("87"));

        assertThatThrownBy(() -> processor.process(mismatched))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("Kafka key must match payload.attempt_id");

        verify(attemptRepository, never()).findByIdForUpdate(any());
        verify(correctionRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"NO_CHAT", "NO_USABLE_TUTOR_RESPONSE"})
    void storesNotEvaluatedAsTerminalWithoutInventingZero(String reason) {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        String event = envelope("SCORE_NOT_EVALUATED", "\"reason\":\"" + reason + "\"");

        assertThat(processor.process(record(event, "SCORE_NOT_EVALUATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getScore()).isNull();
        assertThat(saved.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.NOT_EVALUATED);
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.APPLIED);
        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().score()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 9})
    void acceptsTheConfiguredNumberOfRetriesInsteadOfAssumingSixExecutions(int count) {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        String event = envelope("SCORE_DEFERRED_RETRY_EXHAUSTED", "\"attempt_count\":" + count
                + ",\"occurred_at\":\"2026-09-27T12:00:00Z\"");

        assertThat(processor.process(record(event, "SCORE_DEFERRED_RETRY_EXHAUSTED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getScore()).isNull();
        assertThat(saved.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.ERROR);
        assertThat(saved.getValue().getMessage()).contains("\"attempt_count\":" + count);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DONE", "NOT_EVALUATED", "ERROR"})
    void retainsDeferredEventsAsHistoryAfterAnyTerminalResult(String status) {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.valueOf(status)).responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.process(record(deferred(), "SCORE_DEFERRED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.HISTORICAL);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void recordsContradictoryTerminalResultsWithoutReplacingOrForwardingThem() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.ERROR).responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.CONFLICT);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void acknowledgesAnEquivalentTerminalPayloadWithAnotherEventIdAsHistory() throws Exception {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        String detail = new ObjectMapper().readTree(calculated("87")).path("payload").toString();
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.DONE).message(detail).responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.HISTORICAL);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void rechecksEventIdentityAfterTakingTheAttemptLock() {
        when(correctionRepository.existsByLlmCallId(EVENT_ID)).thenReturn(false, true);
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void retainsAnIncomingConflictWhenLegacyFeedbackIsNotJson() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.DONE).message("Legacy feedback text").build()));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.CONFLICT);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void derivesTheNoChatTerminalResultThroughTheSamePathAsAResultFromT07() {
        attempt = withSubmission();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        var correlation = new KafkaCorrelationContext.Correlation(TRACEPARENT, "request-1");

        assertThat(processor.applyNoChat(UUID.fromString(ATTEMPT_ID), correlation)).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(LlmCorrectionStatus.NOT_EVALUATED);
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.APPLIED);
        assertThat(saved.getValue().getScore()).isNull();
        assertThat(saved.getValue().getMessage()).isEqualTo("{\"reason\":\"NO_CHAT\"}");
        assertThat(saved.getValue().getLlmCallId())
                .isEqualTo(LlmScoreProcessor.noChatEventId(UUID.fromString(ATTEMPT_ID)).toString());
        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().eventType()).isEqualTo("SCORE_NOT_EVALUATED");
        assertThat(update.getValue().eventId()).isEqualTo(LlmScoreProcessor.noChatEventId(UUID.fromString(ATTEMPT_ID)));
        assertThat(update.getValue().attemptId().toString()).isEqualTo(ATTEMPT_ID);
        assertThat(update.getValue().courseCohortId().toString()).isEqualTo(COHORT_ID);
        assertThat(update.getValue().learnerId().toString()).isEqualTo(LEARNER_ID);
        assertThat(update.getValue().score()).isNull();
        assertThat(update.getValue().occurredAt()).isEqualTo(Instant.parse("2026-09-27T12:00:00Z"));
        assertThat(update.getValue().correlation()).isEqualTo(correlation);
    }

    @Test
    void theNoChatIdentityIsStableAndDependsOnlyOnTheAttempt() {
        UUID attemptId = UUID.fromString(ATTEMPT_ID);
        assertThat(LlmScoreProcessor.noChatEventId(attemptId)).isEqualTo(LlmScoreProcessor.noChatEventId(attemptId));
        assertThat(LlmScoreProcessor.noChatEventId(attemptId))
                .isNotEqualTo(LlmScoreProcessor.noChatEventId(UUID.fromString(COHORT_ID)));
    }

    @Test
    void storesTheNoChatTerminalResultOnlyOnce() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(correctionRepository.existsByLlmCallId(
                LlmScoreProcessor.noChatEventId(UUID.fromString(ATTEMPT_ID)).toString())).thenReturn(true);

        assertThat(processor.applyNoChat(UUID.fromString(ATTEMPT_ID), null)).isFalse();

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void doesNotDeriveTheNoChatTerminalResultWhenTheTutorWasNotAllowed() {
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).courseCohortId(COHORT_ID).studentId(LEARNER_ID)
                .llmAllowed(false).build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(processor.applyNoChat(UUID.fromString(ATTEMPT_ID), null)).isFalse();

        verify(correctionRepository, never()).save(any());
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void rejectsTheNoChatTerminalResultOfAnUnknownAttempt() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> processor.applyNoChat(UUID.fromString(ATTEMPT_ID), null))
                .isInstanceOf(InvalidLlmEventException.class);
        verify(correctionRepository, never()).save(any());
    }

    @Test
    void aTerminalResultFromT07KeepsPrecedenceOverTheDerivedNoChatResult() {
        attempt = withSubmission();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.DONE).message("{\"score\":87}").responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.applyNoChat(UUID.fromString(ATTEMPT_ID), null)).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.CONFLICT);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void aLaterCalculatedResultCannotReplaceTheDerivedNoChatResult() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.NOT_EVALUATED).message("{\"reason\":\"NO_CHAT\"}")
                .responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.process(record(calculated("87"), "SCORE_CALCULATED"))).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.CONFLICT);
        verify(scoreForwarder, never()).forward(any());
    }

    @Test
    void anAnnouncedDeferredStateDoesNotBlockTheDerivedNoChatResult() {
        attempt = withSubmission();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(effectiveResults.find(ATTEMPT_ID)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.PENDING).responseDatetime(Instant.EPOCH).build()));

        assertThat(processor.applyNoChat(UUID.fromString(ATTEMPT_ID), null)).isTrue();

        ArgumentCaptor<LlmCorrectionEntity> saved = ArgumentCaptor.forClass(LlmCorrectionEntity.class);
        verify(correctionRepository).save(saved.capture());
        assertThat(saved.getValue().getDisposition()).isEqualTo(LlmResultDisposition.APPLIED);
        verify(scoreForwarder).forward(any());
    }

    @Test
    void usesTheCurrentInstantWhenTheAttemptHasNoSubmissionTime() {
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(processor.applyNoChat(UUID.fromString(ATTEMPT_ID), null)).isTrue();

        ArgumentCaptor<LlmScoreUpdate> update = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder).forward(update.capture());
        assertThat(update.getValue().occurredAt()).isNotNull();
    }

    private AttemptEntity withSubmission() {
        return AttemptEntity.builder().id(ATTEMPT_ID).courseCohortId(COHORT_ID).studentId(LEARNER_ID)
                .submissionDatetime(Instant.parse("2026-09-27T12:00:00Z")).build();
    }

    private String calculated(String score) {
        return envelope("SCORE_CALCULATED", "\"score\":" + score + ","
                + "\"dimensions\":{\"autonomy\":80,\"clarity\":81,\"progression\":82,"
                + "\"compliance\":83,\"efficiency\":84},"
                + "\"evaluator\":{\"provider\":\"fake\",\"model\":\"fake-evaluator-v1\"},"
                + "\"rubric_kind\":\"DEFAULT_INSTITUTIONAL\","
                + "\"rubric_version_id\":\"d13396e1-0643-4c8f-b895-e88743790ad7\"");
    }

    private String deferred() {
        return envelope("SCORE_DEFERRED", "\"reason\":\"MODEL_UNAVAILABLE\","
                + "\"retry_from\":\"2026-09-27T12:05:00Z\"");
    }

    private String underReview() {
        return envelope("SCORE_UNDER_REVIEW", "\"challenge_id\":null,"
                + "\"review_due_at\":\"2026-09-28T08:00:00Z\"");
    }

    private String envelope(String type, String payloadFields) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type
                + "\",\"event_version\":1,\"timestamp\":\"2026-09-27T12:00:00Z\","
                + "\"producer\":\"tema-07-llm-service\","
                + "\"payload\":{\"attempt_id\":\"" + ATTEMPT_ID + "\","
                + "\"course_cohort_id\":\"" + COHORT_ID + "\","
                + "\"learner_id\":\"" + LEARNER_ID + "\"," + payloadFields + "}}";
    }

    private LlmScoreRecord record(String body, String eventType) {
        return new LlmScoreRecord(ATTEMPT_ID, EVENT_ID, eventType,
                TRACEPARENT, "request-1", null, body);
    }
}

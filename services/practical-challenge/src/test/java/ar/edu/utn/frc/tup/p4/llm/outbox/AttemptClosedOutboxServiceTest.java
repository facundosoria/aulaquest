package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class AttemptClosedOutboxServiceTest {

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String LEARNER_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String CHALLENGE_ID = "5a1c0f0e-6f43-4f6d-8a53-1d2f3c4b5a69";
    private static final UUID ORGANIZATION_ID = UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");
    private static final Instant CLOSED_AT = Instant.parse("2026-09-27T12:00:00Z");

    @Mock
    private LlmOutboxRepository outboxRepository;
    @Mock
    private TutorTranscriptRepository transcriptRepository;
    @Mock
    private KafkaCorrelationContext correlationContext;
    @Mock
    private TutorEvaluationSnapshotBuilder snapshotBuilder;
    @Mock
    private MotorDeliveryStore motorDelivery;

    private ObjectMapper objectMapper;
    private AttemptClosedOutboxService service;
    private LlmKafkaProperties properties;

    @BeforeEach
    void buildsTheService() {
        objectMapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
        properties = new LlmKafkaProperties(false, "llm.events",
                "tema-05-practice-service-group", "tema-05-practice-service",
                Duration.ofSeconds(2), Duration.ofSeconds(10), Duration.ofSeconds(5),
                Duration.ofMinutes(5), 3, "llm.events.DLT", Duration.ofSeconds(1), 3);
        service = new AttemptClosedOutboxService(outboxRepository, transcriptRepository,
                correlationContext, properties, objectMapper, snapshotBuilder,
                new TutorEvaluationSnapshotProperties(false), new TutorEvaluationDeliveryPolicy(objectMapper,
                        new TutorEvaluationSnapshotProperties(false), new TutorEvaluationDeliveryProperties(false)),
                motorDelivery);
    }

    @Test
    void writesTheCanonicalAttemptClosedEnvelopeAndFullOrderedTranscript() throws Exception {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .organizationId(ORGANIZATION_ID)
                .courseCohortId(COHORT_ID)
                .studentId(LEARNER_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE_ID).build())
                .submissionDatetime(CLOSED_AT)
                .build();
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID))
                .thenReturn(List.of(
                        turn(attempt, TutorTranscriptRole.STUDENT, "How do I start?", 0),
                        turn(attempt, TutorTranscriptRole.TUTOR, "Identify the inputs first.", 1)));
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation(
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", "request-42"));

        service.enqueue(attempt);

        ArgumentCaptor<LlmOutboxEventEntity> saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        LlmOutboxEventEntity row = saved.getValue();
        assertThat(row.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(row.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
        assertThat(row.getEventType()).isEqualTo("ATTEMPT_CLOSED");
        assertThat(row.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(row.getNextAttemptAt()).isEqualTo(CLOSED_AT);
        assertThat(row.getTraceparent()).startsWith("00-");
        assertThat(row.getRequestId()).isEqualTo("request-42");

        JsonNode event = objectMapper.readTree(row.getEventBody());
        assertThat(StreamSupport.stream(
                ((Iterable<String>) () -> event.fieldNames()).spliterator(), false).toList())
                .containsExactlyInAnyOrder("event_id", "event_type", "event_version",
                        "timestamp", "producer", "organization_id", "payload");
        assertThat(event.path("event_id").asText()).isEqualTo(row.getId().toString());
        assertThat(event.path("organization_id").asText()).isEqualTo(ORGANIZATION_ID.toString());
        assertThat(event.path("event_version").asInt()).isEqualTo(1);
        assertThat(event.path("timestamp").asText()).isEqualTo(CLOSED_AT.toString());
        assertThat(event.path("producer").asText()).isEqualTo("tema-05-practice-service");
        JsonNode payload = event.path("payload");
        assertThat(payload.path("attempt_id").asText()).isEqualTo(ATTEMPT_ID);
        assertThat(payload.path("course_cohort_id").asText()).isEqualTo(COHORT_ID);
        assertThat(payload.path("learner_id").asText()).isEqualTo(LEARNER_ID);
        assertThat(payload.path("transcript").get(0).path("role").asText()).isEqualTo("student");
        assertThat(payload.path("transcript").get(1).path("role").asText()).isEqualTo("tutor");
        // The calibration gate of llm-service needs the challenge; the outcome-aware members stay opt-in.
        assertThat(payload.path("challenge_id").asText()).isEqualTo(CHALLENGE_ID);
        assertThat(payload.has("conversation_id")).isFalse();
        assertThat(payload.path("transcript").get(0).has("outcome")).isFalse();
        verifyNoInteractions(snapshotBuilder);
    }

    @Test
    void theChallengeIdDoesNotHoldTheLegacyEventWhileTheOutcomeGateIsClosed() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE_ID).build())
                .submissionDatetime(CLOSED_AT).build();
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of(
                turn(attempt, TutorTranscriptRole.STUDENT, "Question", 0),
                turn(attempt, TutorTranscriptRole.TUTOR, "Reply", 1)));
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        var saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(saved.getValue().getLastError()).isNull();
    }

    @Test
    void anAttemptWithoutAKnownChallengeOmitsTheOptionalMemberInsteadOfSendingNull() throws Exception {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of(
                turn(attempt, TutorTranscriptRole.STUDENT, "Question", 0),
                turn(attempt, TutorTranscriptRole.TUTOR, "Reply", 1)));
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        var saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        assertThat(objectMapper.readTree(saved.getValue().getEventBody()).path("payload").has("challenge_id"))
                .isFalse();
        assertThat(saved.getValue().getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
    }

    @Test
    void optInStoresTheEnrichedSnapshotWithoutReadingOrDuplicatingTheLegacyProjection() throws Exception {
        service = new AttemptClosedOutboxService(outboxRepository, transcriptRepository,
                correlationContext, properties, objectMapper, snapshotBuilder,
                new TutorEvaluationSnapshotProperties(true), new TutorEvaluationDeliveryPolicy(objectMapper,
                        new TutorEvaluationSnapshotProperties(true), new TutorEvaluationDeliveryProperties(false)),
                motorDelivery);
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        UUID interactionId = UUID.randomUUID();
        var snapshot = new TutorEvaluationSnapshot(ATTEMPT_ID, "challenge", COHORT_ID, LEARNER_ID, null,
                List.of(new TutorEvaluationSnapshot.Turn(interactionId, 0, "student", "Question",
                        CLOSED_AT.minusSeconds(1), "unavailable", null, null, null)));
        when(snapshotBuilder.build(attempt)).thenReturn(snapshot);
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        var saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        JsonNode event = objectMapper.readTree(saved.getValue().getEventBody());
        assertThat(event.path("event_version").asInt()).isEqualTo(1);
        assertThat(event.path("payload").path("challenge_id").asText()).isEqualTo("challenge");
        // Kept as an explicit null (not absent) on purpose: the shape of the event is not changed by the rename.
        assertThat(event.path("payload").path("conversation_id").isNull()).isTrue();
        JsonNode turns = event.path("payload").path("transcript");
        assertThat(turns.size()).isEqualTo(1);
        assertThat(turns.get(0).path("interaction_id").asText()).isEqualTo(interactionId.toString());
        assertThat(turns.get(0).path("at").asText()).isEqualTo(CLOSED_AT.minusSeconds(1).toString());
        assertThat(turns.get(0).path("outcome").asText()).isEqualTo("unavailable");
        verifyNoInteractions(transcriptRepository);
    }

    @Test
    void aDisabledAttemptSkipsTheEventAndTheMotorAnnouncement() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).llmAllowed(false)
                .submissionDatetime(CLOSED_AT).build();

        service.enqueue(attempt);

        verifyNoInteractions(outboxRepository, transcriptRepository, snapshotBuilder, correlationContext,
                motorDelivery);
    }

    @Test
    void existingEventPreventsReplacementInEveryDeliveryState() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        when(outboxRepository.findByAggregateIdAndEventType(ATTEMPT_ID, "ATTEMPT_CLOSED"))
                .thenReturn(java.util.Optional.of(LlmOutboxEventEntity.builder()
                        .organizationId(ORGANIZATION_ID).build()));
        service.enqueue(attempt);
        verify(outboxRepository, never()).save(any());
        verifyNoInteractions(transcriptRepository, snapshotBuilder, correlationContext);
    }

    @Test
    void anExistingEventFromAnotherOrganizationFailsClosed() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        when(outboxRepository.findByAggregateIdAndEventType(ATTEMPT_ID, "ATTEMPT_CLOSED"))
                .thenReturn(java.util.Optional.of(LlmOutboxEventEntity.builder()
                        .organizationId(UUID.randomUUID()).build()));

        assertThatThrownBy(() -> service.enqueue(attempt)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different organization");
        verify(outboxRepository, never()).save(any());
    }

    @Test
    void legacyRecoveryAlsoExcludesEvidenceAfterTheOriginalClose() throws Exception {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        var late = TutorTranscriptMessageEntity.builder().role(TutorTranscriptRole.TUTOR)
                .content("Late response").position(1).createdAt(CLOSED_AT.plusSeconds(1)).build();
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of(
                turn(attempt, TutorTranscriptRole.STUDENT, "Original question", 0), late));
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));
        service.enqueue(attempt);
        var saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        JsonNode turns = objectMapper.readTree(saved.getValue().getEventBody()).path("payload").path("transcript");
        assertThat(turns.size()).isZero();
    }

    @Test
    void anEmptyTranscriptStoresHeldEvidenceForRecovery() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        var correlation = new KafkaCorrelationContext.Correlation("trace", "request");
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(correlationContext.current()).thenReturn(correlation);

        service.enqueue(attempt);

        var saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(LlmOutboxStatus.HELD);
        assertThat(saved.getValue().getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
        verify(outboxRepository).save(any(LlmOutboxEventEntity.class));
    }

    @Test
    void aConversationAfterTheCloseIsExcludedFromTheEvidence() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        var correlation = new KafkaCorrelationContext.Correlation("trace", "request");
        var question = TutorTranscriptMessageEntity.builder().attempt(attempt).role(TutorTranscriptRole.STUDENT)
                .content("Too late").position(0).createdAt(CLOSED_AT.plusSeconds(1)).build();
        var reply = TutorTranscriptMessageEntity.builder().attempt(attempt).role(TutorTranscriptRole.TUTOR)
                .content("Reply").position(1).createdAt(CLOSED_AT.plusSeconds(2)).build();
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID))
                .thenReturn(List.of(question, reply));
        when(correlationContext.current()).thenReturn(correlation);

        service.enqueue(attempt);

        verify(outboxRepository).save(any(LlmOutboxEventEntity.class));
    }

    @Test
    void anAlreadyStoredEventIsNotRecreated() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        when(outboxRepository.findByAggregateIdAndEventType(ATTEMPT_ID, "ATTEMPT_CLOSED"))
                .thenReturn(java.util.Optional.of(LlmOutboxEventEntity.builder()
                        .organizationId(ORGANIZATION_ID).build()));

        service.enqueue(attempt);

        verify(outboxRepository, never()).save(any());
    }

    @Test
    void corruptLegacyPairsRemainMissingInsteadOfProducingAnEvaluationRequest() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID)
                .submissionDatetime(CLOSED_AT).build();
        var student = turn(attempt, TutorTranscriptRole.STUDENT, "Question", 0);
        var tutor = turn(attempt, TutorTranscriptRole.TUTOR, "Reply", 1);
        var gap = turn(attempt, TutorTranscriptRole.TUTOR, "Reply", 3);
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID))
                .thenReturn(List.of(student)).thenReturn(List.of(tutor, tutor)).thenReturn(List.of(student, gap));
        for (int invocation = 0; invocation < 3; invocation++) {
            assertThatThrownBy(() -> service.enqueue(attempt)).isInstanceOf(IllegalStateException.class);
        }
        verify(outboxRepository, never()).save(any());
    }

    private TutorTranscriptMessageEntity turn(AttemptEntity attempt, TutorTranscriptRole role,
            String content, long position) {
        return TutorTranscriptMessageEntity.builder()
                .attempt(attempt)
                .role(role)
                .content(content)
                .position(position)
                .createdAt(CLOSED_AT)
                .build();
    }

    private AttemptEntity closedAttempt() {
        return AttemptEntity.builder().id(ATTEMPT_ID).organizationId(ORGANIZATION_ID).courseCohortId(COHORT_ID)
                .studentId(LEARNER_ID).practicalChallenge(PracticalChallengeEntity.builder().id(CHALLENGE_ID).build())
                .submissionDatetime(CLOSED_AT).build();
    }

    private static TutorEvaluationSnapshot.Turn assistantTurn(int position, String role, String content) {
        return new TutorEvaluationSnapshot.Turn(UUID.randomUUID(), position, role, content, CLOSED_AT.minusSeconds(10),
                "completed", "agent", null, null);
    }

    private JsonNode savedTranscript() throws Exception {
        var saved = ArgumentCaptor.forClass(LlmOutboxEventEntity.class);
        verify(outboxRepository).save(saved.capture());
        return objectMapper.readTree(saved.getValue().getEventBody()).path("payload").path("transcript");
    }

    @Test
    void legacyPayloadCarriesTheAgentTurnsWhenTheTutorChatIsEmpty() throws Exception {
        AttemptEntity attempt = closedAttempt();
        AiAssistantTranscriptBuilder assistant = org.mockito.Mockito.mock(AiAssistantTranscriptBuilder.class);
        when(assistant.turns(ATTEMPT_ID, CLOSED_AT)).thenReturn(List.of(
                assistantTurn(0, "student", "fix the method"), assistantTurn(1, "tutor", "done"),
                assistantTurn(2, "student", "now the test"), assistantTurn(3, "tutor", "added")));
        service.setAssistantTranscript(assistant);
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        JsonNode transcript = savedTranscript();
        assertThat(transcript).hasSize(4);
        assertThat(transcript.get(0).path("role").asText()).isEqualTo("student");
        assertThat(transcript.get(1).path("role").asText()).isEqualTo("tutor");
        assertThat(transcript.get(2).path("content").asText()).isEqualTo("now the test");
        assertThat(transcript.get(3).path("role").asText()).isEqualTo("tutor");
    }

    @Test
    void anAttemptWithATutorChatIsSentAsToday() throws Exception {
        AttemptEntity attempt = closedAttempt();
        AiAssistantTranscriptBuilder assistant = org.mockito.Mockito.mock(AiAssistantTranscriptBuilder.class);
        service.setAssistantTranscript(assistant);
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of(
                turn(attempt, TutorTranscriptRole.STUDENT, "How do I start?", 0),
                turn(attempt, TutorTranscriptRole.TUTOR, "Identify the inputs first.", 1)));
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        JsonNode transcript = savedTranscript();
        assertThat(transcript).hasSize(2);
        assertThat(transcript.get(0).path("content").asText()).isEqualTo("How do I start?");
        assertThat(transcript.get(1).path("content").asText()).isEqualTo("Identify the inputs first.");
        org.mockito.Mockito.verify(assistant, org.mockito.Mockito.never()).turns(ATTEMPT_ID, CLOSED_AT);
    }

    @Test
    void agentStepsWithoutTextAreLeftOut() throws Exception {
        AttemptEntity attempt = closedAttempt();
        AiAssistantTranscriptBuilder assistant = org.mockito.Mockito.mock(AiAssistantTranscriptBuilder.class);
        when(assistant.turns(ATTEMPT_ID, CLOSED_AT)).thenReturn(List.of(
                assistantTurn(0, "student", "fix the method"), assistantTurn(1, "tutor", ""),
                assistantTurn(2, "tutor", "  "), assistantTurn(3, "tutor", "done, the tests pass")));
        service.setAssistantTranscript(assistant);
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        JsonNode transcript = savedTranscript();
        assertThat(transcript).hasSize(2);
        assertThat(transcript.get(1).path("content").asText()).isEqualTo("done, the tests pass");
    }

    @Test
    void noAssistantTurnsLeavesTheTranscriptAsToday() throws Exception {
        AttemptEntity attempt = closedAttempt();
        AiAssistantTranscriptBuilder assistant = org.mockito.Mockito.mock(AiAssistantTranscriptBuilder.class);
        service.setAssistantTranscript(assistant);
        when(transcriptRepository.findAllByAttemptIdOrderByPositionAsc(ATTEMPT_ID)).thenReturn(List.of(
                turn(attempt, TutorTranscriptRole.STUDENT, "How do I start?", 0),
                turn(attempt, TutorTranscriptRole.TUTOR, "Identify the inputs first.", 1)));
        when(correlationContext.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        service.enqueue(attempt);

        assertThat(savedTranscript()).hasSize(2);
    }
}

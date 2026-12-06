package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

/** Creates the durable ATTEMPT_CLOSED event inside the freeze transaction. */
@Service
@Slf4j
@RequiredArgsConstructor
@EnableConfigurationProperties(TutorEvaluationSnapshotProperties.class)
@SuppressWarnings("PMD.CommentSize")
public class AttemptClosedOutboxService {

    /** Canonical event type consumed by llm-service. */
    public static final String EVENT_TYPE = "ATTEMPT_CLOSED";
    /** First published version of the event contract. */
    private static final int EVENT_VERSION = 1;

    /** Durable event repository. */
    private final LlmOutboxRepository outboxRepository;
    /** Ordered transcript repository. */
    private final TutorTranscriptRepository transcriptRepository;
    /** Current request correlation supplier. */
    private final KafkaCorrelationContext correlationContext;
    /** LLM event configuration. */
    private final LlmKafkaProperties properties;
    /** JSON serializer. */
    private final ObjectMapper objectMapper;
    /** Outcome-aware snapshot preparation, isolated from the current contract. */
    private final TutorEvaluationSnapshotBuilder snapshotBuilder;
    /** Explicit rollout gate pending T07 acceptance. */
    private final TutorEvaluationSnapshotProperties snapshotProperties;
    /** Pilot limits and peer readiness, without modifying evidence. */
    private final TutorEvaluationDeliveryPolicy deliveryPolicy;

    /** Writer of the derived agent edit events, when wired. */
    private ar.edu.utn.frc.tup.p4.assessment.evidence.application.AgentEditEventWriter agentEditWriter;

    /** Builder of the assistant turns, when wired. */
    private AiAssistantTranscriptBuilder assistantTranscript;

    /** Announcement intent stored in the same freeze transaction. */
    private final ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore motorDelivery;

    /**
     * Stores an immutable event for the newly closed attempt.
     * @param attempt closed attempt
     */
    public void enqueue(AttemptEntity attempt) {
        if (!attempt.isLlmAllowed()) {
            return;
        }
        motorDelivery.announce(attempt);
        materializeAgentEdits(attempt);
        if (attempt.getOrganizationId() == null) {
            throw new IllegalStateException("Cannot enqueue ATTEMPT_CLOSED without an organization");
        }
        var existing = outboxRepository.findByAggregateIdAndEventType(attempt.getId(), EVENT_TYPE);
        if (existing.isPresent()) {
            if (!attempt.getOrganizationId().equals(existing.get().getOrganizationId())) {
                throw new IllegalStateException("Existing ATTEMPT_CLOSED event has a different organization");
            }
            return;
        }
        UUID eventId = UUID.randomUUID();
        Instant occurredAt = attempt.getSubmissionDatetime();
        Object payload = snapshotProperties.enabled() ? snapshotBuilder.build(attempt) : legacyPayload(attempt);
        LlmEventEnvelope<Object> envelope = new LlmEventEnvelope<>(eventId, EVENT_TYPE,
                EVENT_VERSION, occurredAt, properties.producer(), attempt.getOrganizationId(), payload);
        KafkaCorrelationContext.Correlation correlation = correlationContext.current();
        String body = json(envelope);
        String retentionReason = deliveryPolicy.retentionReason(body);
        outboxRepository.save(LlmOutboxEventEntity.builder()
                .id(eventId)
                .aggregateId(attempt.getId())
                .organizationId(attempt.getOrganizationId())
                .eventType(EVENT_TYPE)
                .eventBody(body)
                .traceparent(correlation.traceparent())
                .requestId(correlation.requestId())
                .status(retentionReason == null ? LlmOutboxStatus.PENDING : LlmOutboxStatus.HELD)
                .lastError(retentionReason)
                .attempts(0)
                .createdAt(occurredAt)
                .nextAttemptAt(occurredAt)
                .build());
    }

    /**
     * Wires the writer of the derived agent edit events. Without it nothing is derived at closing.
     * @param writer the writer
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAgentEditEventWriter(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AgentEditEventWriter writer) {
        this.agentEditWriter = writer;
    }

    private void materializeAgentEdits(AttemptEntity attempt) {
        if (agentEditWriter == null) {
            return;
        }
        try {
            agentEditWriter.materialize(attempt.getId());
        } catch (RuntimeException failure) {
            // The reads derive the same facts, so a failure here must never block the closing of the attempt.
            log.warn("AGENT_EDIT_APPLIED could not be stored for attempt {}", attempt.getId(), failure);
        }
    }

    /**
     * Wires the builder of the assistant (Ask and Agent) turns. Without it the legacy payload only has the tutor.
     * @param builder the builder
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAssistantTranscript(AiAssistantTranscriptBuilder builder) {
        this.assistantTranscript = builder;
    }

    // The Ask and Agent conversation, in order. A step that only called tools has no text: it is left out, so it
    // neither counts against the turn limit of the event nor reaches the evaluator as an empty answer.
    private List<TranscriptTurn> assistantTurns(AttemptEntity attempt) {
        if (assistantTranscript == null) {
            return List.of();
        }
        return assistantTranscript.turns(attempt.getId(), attempt.getSubmissionDatetime()).stream()
                .filter(turn -> turn.content() != null && !turn.content().isBlank())
                .map(turn -> new TranscriptTurn("student".equals(turn.role()) ? "student" : "tutor", turn.content()))
                .toList();
    }

    private AttemptClosedPayload legacyPayload(AttemptEntity attempt) {
        var messages = transcriptRepository.findAllByAttemptIdOrderByPositionAsc(attempt.getId());
        List<TranscriptTurn> transcript = new ArrayList<>();
        for (int position = 0; position < messages.size(); position += 2) {
            if (position + 1 >= messages.size()) {
                throw new IllegalStateException("Tutor transcript contains an incomplete exchange");
            }
            var question = messages.get(position);
            var response = messages.get(position + 1);
            if (question.getRole() != TutorTranscriptRole.STUDENT || response.getRole() != TutorTranscriptRole.TUTOR
                    || response.getPosition() != question.getPosition() + 1) {
                throw new IllegalStateException("Tutor transcript contains an inconsistent exchange");
            }
            if (!question.getCreatedAt().isAfter(attempt.getSubmissionDatetime())
                    && !response.getCreatedAt().isAfter(attempt.getSubmissionDatetime())) {
                transcript.add(new TranscriptTurn("student", question.getContent()));
                transcript.add(new TranscriptTurn("tutor", response.getContent()));
            }
        }
        if (transcript.isEmpty()) {
            // Only an attempt without a Socratic chat gets the assistant conversation: one with a chat is evaluated
            // as before, and adding the agent steps could push its event over the delivery limits and hold it.
            transcript.addAll(assistantTurns(attempt));
        }
        // Same id the tutor calls and the enriched snapshot already give llm-service.
        String challengeId = attempt.getPracticalChallenge() == null ? null : attempt.getPracticalChallenge().getId();
        return new AttemptClosedPayload(
                attempt.getId(), challengeId, attempt.getCourseCohortId(), attempt.getStudentId(), transcript);
    }

    private String json(LlmEventEnvelope<?> event) {
        try {
            return objectMapper.writer()
                    .without(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .writeValueAsString(event);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not serialize ATTEMPT_CLOSED", failure);
        }
    }

    /**
     * LLM input payload.
     * @param attemptId closed attempt identifier
     * @param challengeId challenge of the attempt, which llm-service needs to apply its calibration gate;
     *                    left out when unknown, since the contract makes it optional
     * @param courseCohortId course cohort identifier
     * @param learnerId learner identifier
     * @param transcript complete ordered tutor transcript
     */
    public record AttemptClosedPayload(@JsonProperty("attempt_id") String attemptId,
                                       @JsonProperty("challenge_id")
                                       @JsonInclude(JsonInclude.Include.NON_NULL) String challengeId,
                                       @JsonProperty("course_cohort_id") String courseCohortId,
                                       @JsonProperty("learner_id") String learnerId,
                                       @JsonProperty("transcript") List<TranscriptTurn> transcript) {
    }

    /**
     * One transcript item.
     * @param role student or tutor
     * @param content message content
     */
    public record TranscriptTurn(String role, String content) {
    }
}

package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentResolution;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteResolutionService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class LlmEventsConsumerTest {

    private static final String TOPIC = "llm.events";
    private static final String PRODUCER = "tema-07-llm-service";
    private static final String RESOLVED = "AGENT_MENTION_RESOLVED";
    private static final UUID NOTE_ID = UUID.fromString("e5f6a7b8-6666-4c7d-9e8f-000000000050");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private AgentNoteResolutionService resolutionService;
    private Acknowledgment acknowledgment;
    private LlmEventsConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        processedEventRepository = mock(ProcessedEventRepository.class);
        resolutionService = mock(AgentNoteResolutionService.class);
        acknowledgment = mock(Acknowledgment.class);
        consumer = new LlmEventsConsumer(objectMapper, processedEventRepository, resolutionService, PRODUCER);
    }

    private static Map<String, Object> answered() {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("request_id", NOTE_ID.toString());
        body.put("source", "COMMUNITY");
        body.put("course_cohort_id", COHORT_ID.toString());
        body.put("context_type", "FORUM_ANSWER");
        body.put("context_id", UUID.randomUUID().toString());
        body.put("message_id", UUID.randomUUID().toString());
        body.put("status", "ANSWERED");
        body.put("reply_text", "Un record es inmutable.");
        body.put("citations", List.of(Map.of("document_name", "Unidad 3.pdf", "chunk_index", 4)));
        body.put("resolved_at", "2026-10-22T18:00:05Z");
        return body;
    }

    private String envelope(final String eventId, final String eventType, final Map<String, Object> body)
            throws Exception {
        return objectMapper.writeValueAsString(new Envelope(eventId, eventType, 1, "2026-10-22T18:00:05Z",
                PRODUCER, objectMapper.valueToTree(body), TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("AGENT_MENTION_RESOLVED de COMMUNITY completa la nota con texto y fuentes")
    void resolvedEventCompletesTheNote() throws Exception {
        final UUID eventId = UUID.randomUUID();

        consumer.handle(envelope(eventId.toString(), RESOLVED, answered()), TOPIC, acknowledgment);

        final ArgumentCaptor<AgentResolution> captor = ArgumentCaptor.forClass(AgentResolution.class);
        verify(resolutionService).resolve(eq(eventId), eq(TOPIC), eq(TestOrganizations.ORGANIZATION_ID), captor.capture());
        final AgentResolution resolution = captor.getValue();
        assertThat(resolution.requestId()).isEqualTo(NOTE_ID);
        assertThat(resolution.cohortId()).isEqualTo(COHORT_ID);
        assertThat(resolution.status()).isEqualTo(AgentNoteStatus.READY);
        assertThat(resolution.replyText()).isEqualTo("Un record es inmutable.");
        assertThat(objectMapper.readTree(resolution.citationsJson()).get(0).get("document_name").asText())
                .isEqualTo("Unidad 3.pdf");
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Una respuesta sin texto ni fuentes llega como nulos")
    void resolvedWithoutReplyOrCitations() throws Exception {
        final Map<String, Object> body = answered();
        body.put("status", "QUOTA_EXCEEDED");
        body.remove("reply_text");
        body.remove("citations");
        body.put("retry_after_seconds", 3600);

        consumer.handle(envelope(UUID.randomUUID().toString(), RESOLVED, body), TOPIC, acknowledgment);

        final ArgumentCaptor<AgentResolution> captor = ArgumentCaptor.forClass(AgentResolution.class);
        verify(resolutionService).resolve(any(), eq(TOPIC), eq(TestOrganizations.ORGANIZATION_ID), captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(AgentNoteStatus.LIMITED);
        assertThat(captor.getValue().replyText()).isNull();
        assertThat(captor.getValue().citationsJson()).isNull();
    }

    @Test
    @DisplayName("Las respuestas para el chat se ignoran y se confirma el offset")
    void chatAnswersAreIgnored() throws Exception {
        final Map<String, Object> body = answered();
        body.put("source", "CHAT");

        consumer.handle(envelope(UUID.randomUUID().toString(), RESOLVED, body), TOPIC, acknowledgment);

        verify(resolutionService, never()).resolve(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Otros eventos de llm.events se ignoran sin tocar la base")
    void otherEventTypesAreIgnored() throws Exception {
        consumer.handle(envelope(UUID.randomUUID().toString(), "SCORE_CALCULATED", Map.of("x", "y")),
                TOPIC, acknowledgment);

        verify(resolutionService, never()).resolve(any(), any(), any(), any());
        verify(processedEventRepository, never()).exists(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un evento ya procesado no vuelve a resolverse")
    void duplicateEventIsSkipped() throws Exception {
        final UUID eventId = UUID.randomUUID();
        when(processedEventRepository.exists(eventId, TOPIC, TestOrganizations.ORGANIZATION_ID)).thenReturn(true);

        consumer.handle(envelope(eventId.toString(), RESOLVED, answered()), TOPIC, acknowledgment);

        verify(resolutionService, never()).resolve(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un payload sin request_id o con status desconocido va al DLT")
    void invalidPayloadIsRejected() throws Exception {
        final Map<String, Object> withoutRequest = answered();
        withoutRequest.remove("request_id");
        final Map<String, Object> unknownStatus = answered();
        unknownStatus.put("status", "MAYBE");
        final Map<String, Object> badCohort = answered();
        badCohort.put("course_cohort_id", "not-a-uuid");
        final Map<String, Object> badCitations = answered();
        badCitations.put("citations", "Unidad 3");
        final Map<String, Object> numericStatus = answered();
        numericStatus.put("status", 1);

        for (final Map<String, Object> body : List.of(withoutRequest, unknownStatus, badCohort, badCitations,
                numericStatus)) {
            final String record = envelope(UUID.randomUUID().toString(), RESOLVED, body);
            assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verify(resolutionService, never()).resolve(any(), any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Un evento de otro productor se descarta en silencio")
    void otherProducerIsDiscarded() throws Exception {
        final String record = objectMapper.writeValueAsString(new Envelope(UUID.randomUUID().toString(),
                RESOLVED, 1, "2026-10-22T18:00:05Z", "tema-11-chat", objectMapper.valueToTree(answered()), TestOrganizations.ORGANIZATION_ID));

        consumer.handle(record, TOPIC, acknowledgment);

        verify(resolutionService, never()).resolve(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un tipo no manejado sin organization_id se confirma sin fallar")
    void unhandledEventWithoutOrganizationIsSkipped() throws Exception {
        final String record = objectMapper.writeValueAsString(new Envelope(UUID.randomUUID().toString(),
                "SOME_GLOBAL_EVENT", 1, "2026-10-22T18:00:05Z", PRODUCER,
                objectMapper.valueToTree(Map.of()), null));

        consumer.handle(record, TOPIC, acknowledgment);

        verifyNoInteractions(resolutionService);
        verify(acknowledgment).acknowledge();
    }
}

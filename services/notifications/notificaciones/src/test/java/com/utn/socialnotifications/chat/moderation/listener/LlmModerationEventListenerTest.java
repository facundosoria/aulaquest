package com.utn.socialnotifications.chat.moderation.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationProcessedEvent;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationProcessedEventRepository;
import com.utn.socialnotifications.chat.moderation.service.ChatModerationIncidentService;
import com.utn.socialnotifications.chat.moderation.service.TextNormalizationService;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.service.ModerationHoldService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link LlmModerationEventListener} (HU 4/2 / T04).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 4/2 / T04 - LLM Moderation Deferred Kafka Event Listener Tests")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class LlmModerationEventListenerTest {

    @Mock
    private ModerationHoldService holdService;

    @Mock
    private ChatModerationIncidentRepository incidentRepository;

    @Mock
    private ApprovedMessageCacheService cacheService;

    @Mock
    private TextNormalizationService normalizationService;

    @Mock
    private ChatModerationProcessedEventRepository processedEventRepository;

    private ObjectMapper objectMapper;
    private LlmModerationEventListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        // The listener now records incidents through the service instead of the repository, which is
        // what keeps the transport layer out of the repositories. The service is wrapped around the
        // mock rather than mocked itself, so these tests keep asserting the row that ends up stored.
        lenient().when(incidentRepository.save(any(ChatModerationIncident.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        listener = new LlmModerationEventListener(
                holdService,
                new ChatModerationIncidentService(
                        incidentRepository,
                        mock(ChatChannelMemberRepository.class),
                        processedEventRepository
                ),
                cacheService,
                normalizationService,
                objectMapper
        );
    }

    @Test
    @DisplayName("Should apply ALLOW deferred decision via holdService")
    void shouldApplyAllowedDeferredDecision() {
        UUID messageId = UUID.randomUUID();

        listener.onLlmEvent(resolvedEnvelope(messageId, "ALLOW", "LOW", null));

        verify(holdService).resolve(messageId, ModerationStatus.ALLOWED);
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should apply BLOCK with MEDIUM severity and create incident")
    void shouldApplyBlockedDeferredDecisionWithMediumSeverity() {
        UUID messageId = UUID.randomUUID();
        when(incidentRepository.findByMessageId(messageId)).thenReturn(Optional.empty());

        listener.onLlmEvent(resolvedEnvelope(messageId, "BLOCK", "MEDIUM", "OFFENSIVE"));

        verify(holdService).resolve(messageId, ModerationStatus.BLOCKED);

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(messageId, incident.getMessageId());
        assertEquals(IncidentStatus.PENDING, incident.getStatus());
        assertEquals(ModerationSeverity.MEDIUM, incident.getSeverity());
        assertEquals("OFFENSIVE", incident.getCategory());
        assertFalse(incident.isRetentionHold());
    }

    @Test
    @DisplayName("Should apply BLOCK with HIGH severity and invoke resolveBlockedWithAlert on holdService")
    void shouldApplyBlockedDeferredDecisionWithHighSeverity() {
        UUID messageId = UUID.randomUUID();
        UUID decisionId = UUID.fromString("b1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6e");
        when(incidentRepository.findByMessageId(messageId)).thenReturn(Optional.empty());

        listener.onLlmEvent(resolvedEnvelope(messageId, "BLOCK", "HIGH", "THREAT"));

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(ModerationSeverity.HIGH, incident.getSeverity());
        assertEquals("THREAT", incident.getCategory());
        assertTrue(incident.isRetentionHold());
        assertEquals(decisionId, incident.getDecisionId());

        verify(holdService).resolveBlockedWithAlert(
                org.mockito.ArgumentMatchers.eq(messageId),
                org.mockito.ArgumentMatchers.eq(incident.getIncidentId()),
                org.mockito.ArgumentMatchers.eq("THREAT"),
                org.mockito.ArgumentMatchers.eq(decisionId)
        );
    }

    @Test
    @DisplayName("Should route to manual review when decision is EXPIRED")
    void shouldApplyExpiredDeferredDecision() {
        UUID messageId = UUID.randomUUID();
        when(incidentRepository.findByMessageId(messageId)).thenReturn(Optional.empty());

        listener.onLlmEvent(expiredEnvelope(messageId));

        verify(holdService).resolve(messageId, ModerationStatus.BLOCKED);
        verify(holdService, never()).resolve(messageId, ModerationStatus.ALLOWED);

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(IncidentStatus.PENDING, incident.getStatus());
        assertEquals("EXPIRED_MANUAL_REVIEW", incident.getCategory());
    }

    @Test
    @DisplayName("Should apply ALLOW/LOW resolved by the deterministic fallback like any other ALLOW")
    void shouldApplyAllowedDecisionResolvedByDeterministicFallback() {
        UUID messageId = UUID.randomUUID();

        listener.onLlmEvent(resolvedEnvelope(messageId, "ALLOW", "LOW", null, "deterministic"));

        verify(holdService).resolve(messageId, ModerationStatus.ALLOWED);
        verify(incidentRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"deterministic", "llama-guard", "omni-moderation"})
    @DisplayName("Should apply the same decision whatever classifier_used says")
    void shouldNotBranchOnClassifierUsed(String classifier) {
        UUID messageId = UUID.randomUUID();

        listener.onLlmEvent(resolvedEnvelope(messageId, "ALLOW", "LOW", null, classifier));

        verify(holdService).resolve(messageId, ModerationStatus.ALLOWED);
        verify(holdService, never()).resolve(messageId, ModerationStatus.BLOCKED);
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should apply BLOCK/HIGH resolved by the deterministic fallback with the usual alert")
    void shouldApplyBlockedDecisionResolvedByDeterministicFallback() {
        UUID messageId = UUID.randomUUID();
        UUID decisionId = UUID.fromString("b1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6e");
        when(incidentRepository.findByMessageId(messageId)).thenReturn(Optional.empty());

        listener.onLlmEvent(resolvedEnvelope(messageId, "BLOCK", "HIGH", "THREAT", "deterministic"));

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());
        verify(holdService).resolveBlockedWithAlert(
                org.mockito.ArgumentMatchers.eq(messageId),
                org.mockito.ArgumentMatchers.eq(captor.getValue().getIncidentId()),
                org.mockito.ArgumentMatchers.eq("THREAT"),
                org.mockito.ArgumentMatchers.eq(decisionId)
        );
    }

    @Test
    @DisplayName("Should ignore unknown event types")
    void shouldIgnoreIrrelevantEventTypes() {
        String jsonEnvelope = """
        {
          "eventId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
          "event_type": "LLM_CALIBRATION_UPDATED",
          "eventVersion": 1,
          "timestamp": "2026-10-06T14:00:00Z",
          "producer": "tema-07-llm-service",
          "payload": {}
        }
        """;

        listener.onLlmEvent(jsonEnvelope);

        verify(holdService, never()).resolve(any(), any());
    }

    @Test
    @DisplayName("Should handle malformed or blank JSON gracefully")
    void shouldHandleMalformedJsonGracefully() {
        listener.onLlmEvent("");
        listener.onLlmEvent(null);
        listener.onLlmEvent("not a json");

        verify(holdService, never()).resolve(any(), any());
    }

    @Test
    @DisplayName("Should skip event when eventId was already processed")
    void shouldSkipProcessingWhenEventAlreadyProcessed() {
        final UUID eventId = UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");
        when(processedEventRepository.existsByEventId(eventId)).thenReturn(true);

        final UUID messageId = UUID.randomUUID();
        listener.onLlmEvent(resolvedEnvelope(messageId, "ALLOW", "LOW", null));

        verify(holdService, never()).resolve(any(), any());
        verify(incidentRepository, never()).save(any());
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should process event when envelope uses camelCase eventType")
    void shouldProcessEventWithCamelCaseEventType() {
        final UUID messageId = UUID.randomUUID();
        final String envelope = """
        {
          "event_id": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
          "eventType": "MODERATION_DECISION_RESOLVED",
          "payload": {
            "message_id": "%s",
            "decision": "ALLOW",
            "severity": "LOW"
          }
        }
        """.formatted(messageId);

        listener.onLlmEvent(envelope);

        verify(holdService).resolve(messageId, ModerationStatus.ALLOWED);
        verify(processedEventRepository).save(any(ChatModerationProcessedEvent.class));
    }

    private static String resolvedEnvelope(final UUID messageId,
                                           final String decision,
                                           final String severity,
                                           final String category) {
        return resolvedEnvelope(messageId, decision, severity, category, null);
    }

    private static String resolvedEnvelope(final UUID messageId,
                                           final String decision,
                                           final String severity,
                                           final String category,
                                           final String classifierUsed) {
        return """
        {
          "eventId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
          "event_type": "MODERATION_DECISION_RESOLVED",
          "eventVersion": 1,
          "timestamp": "2026-10-06T14:00:00Z",
          "producer": "tema-07-llm-service",
          "payload": {
            "message_id": "%s",
            "decision": "%s",
            "severity": "%s",
            "category": %s,
            "decision_id": "b1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6e",
            "classifier_used": %s,
            "resolved_at": "2026-10-06T14:00:00Z"
          }
        }
        """.formatted(messageId, decision, severity, jsonStringOrNull(category),
                jsonStringOrNull(classifierUsed));
    }

    private static String expiredEnvelope(final UUID messageId) {
        return """
        {
          "eventId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
          "event_type": "MODERATION_DECISION_EXPIRED",
          "eventVersion": 1,
          "timestamp": "2026-10-07T14:00:00Z",
          "producer": "tema-07-llm-service",
          "payload": {
            "message_id": "%s",
            "decision_id": "e1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6f",
            "expired_at": "2026-10-07T14:00:00Z"
          }
        }
        """.formatted(messageId);
    }

    private static String jsonStringOrNull(final String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }
}

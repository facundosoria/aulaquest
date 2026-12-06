package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.listener.LlmModerationEventListener;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.LlmCategory;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.service.ModerationHoldService;
import com.utn.socialnotifications.chat.service.ModerationService;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * End-to-end integration test suite for Capa 2 LLM moderation pipeline (HU 4/2 / T06).
 */
@SpringBootTest
@Transactional
@DisplayName("HU 4/2 / T06 — Capa 2 LLM Moderation End-to-End Integration Suite")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
class LlmModerationPipelineIntegrationTest {

    @Autowired
    private ModerationService moderationService;

    @Autowired
    private ModerationDictionaryRepository dictionaryRepository;

    @Autowired
    private LexicalFilterService lexicalFilterService;

    @Autowired
    private ApprovedMessageCacheService cacheService;

    @Autowired
    private ChatModerationIncidentRepository incidentRepository;

    @Autowired
    private ChatModerationIncidentService incidentService;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private ModerationOutboxRepository outboxRepository;

    @Autowired
    private ModerationOutboxService outboxService;

    @Autowired
    private TextNormalizationService textNormalizationService;

    @Autowired
    private ModerationHoldService holdService;

    @Autowired
    private ObjectMapper objectMapper;

    private LlmModerationEventListener eventListener;

    @MockitoBean
    private LlmModerationClient llmClient;

    private UUID channelId;
    private UUID authorId;

    @BeforeEach
    void setUp() {
        channelId = UUID.randomUUID();
        authorId = UUID.randomUUID();

        eventListener = new LlmModerationEventListener(
                holdService,
                incidentService,
                cacheService,
                textNormalizationService,
                objectMapper
        );

        final ChatChannel channel = ChatFixtures.channel(channelId, "Test Room");
        channelRepository.saveAndFlush(channel);
        memberRepository.saveAndFlush(ChatFixtures.member(channelId, authorId));

        dictionaryRepository.save(ModerationDictionaryTerm.builder()
                .term("dudosoterm")
                .category(TermCategory.SUSPECT)
                .isRegex(false)
                .build());
        dictionaryRepository.flush();

        lexicalFilterService.reloadDictionary();
    }

    @Test
    @DisplayName("Should pass message without recording incident or caching in Capa 0 when LLM responds ALLOW")
    void shouldAllowMessageWithoutCachingWhenLlmApproves() {
        final UUID messageId = UUID.randomUUID();
        final String text = "hola este es un dudosoterm mensaje";

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW,
                LlmSeverity.LOW,
                null,
                UUID.randomUUID(),
                "omni-moderation",
                50
        ));

        final ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, text);

        assertEquals(ModerationVerdict.PASS, verdict);
        assertFalse(incidentRepository.findByMessageId(messageId).isPresent());
        final String hash = cacheService.computeHash(textNormalizationService.normalize(text));
        assertFalse(cacheService.containsHash(hash));
    }

    @Test
    @DisplayName("Should block message and record incident when LLM responds BLOCK with MEDIUM severity")
    void shouldBlockMessageAndCreateIncidentOnMediumSeverity() {
        final UUID messageId = UUID.randomUUID();
        final String text = "sos un dudosoterm molesto";

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.BLOCK,
                LlmSeverity.MEDIUM,
                LlmCategory.OFFENSIVE,
                UUID.randomUUID(),
                "llama-guard",
                80
        ));

        final ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, text);
        moderationService.persistPendingIncident(messageId);

        assertEquals(ModerationVerdict.BLOCKED, verdict);

        final ChatModerationIncident incident = incidentRepository
                .findByMessageId(messageId)
                .orElse(null);

        assertNotNull(incident);
        assertEquals(ModerationSeverity.MEDIUM, incident.getSeverity());
        assertEquals("OFFENSIVE", incident.getCategory());
        assertFalse(incident.isRetentionHold());
    }

    @Test
    @DisplayName("Should block message and engage retention hold when LLM flags HIGH severity")
    void shouldBlockMessageAndSetRetentionHoldOnHighSeverity() {
        final UUID messageId = UUID.randomUUID();
        final String text = "amenaza con dudosoterm grave";

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.BLOCK,
                LlmSeverity.HIGH,
                LlmCategory.THREAT,
                UUID.randomUUID(),
                "omni-moderation",
                65
        ));

        final ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, text);
        moderationService.persistPendingIncident(messageId);

        assertEquals(ModerationVerdict.BLOCKED, verdict);

        final ChatModerationIncident incident = incidentRepository
                .findByMessageId(messageId)
                .orElse(null);

        assertNotNull(incident);
        assertEquals(ModerationSeverity.HIGH, incident.getSeverity());
        assertEquals("THREAT", incident.getCategory());
        assertTrue(incident.isRetentionHold());

        final List<ModerationOutboxEvent> pendingOutbox = outboxRepository
                .findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        assertTrue(pendingOutbox.stream().anyMatch(e ->
                "MODERATION_INCIDENT_CREATED".equals(e.getEventType())));
    }

    @Test
    @DisplayName("Should exclude BLOCKED messages from history queries (CA4 / T05)")
    void shouldExcludeBlockedMessagesFromHistoryPage() {
        final UUID allowedMsgId = UUID.randomUUID();
        final UUID blockedMsgId = UUID.randomUUID();

        final ChatMessage allowedMsg = ChatFixtures.message(
                allowedMsgId, channelId, authorId, "mensaje permitido", false, Instant.now()
        );
        final ChatMessage blockedMsg = ChatFixtures.message(
                blockedMsgId, channelId, authorId, "mensaje bloqueado", true, Instant.now()
        );

        messageRepository.saveAndFlush(allowedMsg);
        messageRepository.saveAndFlush(blockedMsg);

        final List<ChatMessage> history = messageRepository.findFirstHistoryPage(
                channelId, authorId, org.springframework.data.domain.Limit.of(50)
        );

        assertFalse(history.isEmpty());
        assertTrue(history.stream().anyMatch(m -> m.getId().equals(allowedMsgId)));
        assertFalse(history.stream().anyMatch(m -> m.getId().equals(blockedMsgId)));
    }

    @Test
    @DisplayName("Should retain message on PENDING and transition to ALLOWED when deferred event arrives")
    void shouldHandlePendingAndTransitionWhenResolvedEventArrives() {
        final UUID messageId = UUID.randomUUID();
        final String text = "mensaje en revision dudosoterm";

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.PENDING,
                null,
                null,
                null,
                null,
                1500
        ));

        final ChatMessage pendingMessage = ChatFixtures.message(
                messageId, channelId, authorId, text, false, Instant.now()
        );
        pendingMessage.applyModeration(ModerationStatus.PENDING);
        messageRepository.saveAndFlush(pendingMessage);

        final ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, text);
        assertEquals(ModerationVerdict.DEFERRED, verdict);

        final String kafkaPayload = """
        {
          "eventId": "f1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
          "event_type": "MODERATION_DECISION_RESOLVED",
          "eventVersion": 1,
          "timestamp": "2026-10-06T14:30:00Z",
          "producer": "tema-07-llm-service",
          "payload": {
            "message_id": "%s",
            "decision": "ALLOW",
            "severity": "LOW",
            "category": null,
            "decision_id": "c1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6e",
            "resolved_at": "2026-10-06T14:30:00Z"
          }
        }
        """.formatted(messageId);

        eventListener.onLlmEvent(kafkaPayload);

        final ChatMessage resolved = messageRepository.findById(messageId).orElse(null);
        assertNotNull(resolved);
        assertEquals(ModerationStatus.ALLOWED, resolved.getModerationStatus());
    }

    @Test
    @DisplayName("Should enqueue reversal event to transactional outbox on appeal accept")
    void shouldEnqueueReversalToOutbox() {
        final UUID messageId = UUID.randomUUID();
        final UUID decisionId = UUID.randomUUID();

        final ModerationOutboxEvent enqueued = outboxService.enqueueDecisionReversed(
                messageId, decisionId);

        assertNotNull(enqueued);
        assertEquals(OutboxStatus.PENDING, enqueued.getStatus());
        assertEquals("MODERATION_DECISION_REVERSED", enqueued.getEventType());

        final List<ModerationOutboxEvent> pending = outboxRepository
                .findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        assertFalse(pending.isEmpty());
        assertTrue(pending.stream().anyMatch(e -> e.getEventId().equals(enqueued.getEventId())));
    }
}

package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.dto.ModerationIncidentCreatedPayload;
import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.LlmCategory;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.service.LlmModerationClient;
import com.utn.socialnotifications.chat.moderation.service.LocalModerationPipelineService;
import com.utn.socialnotifications.chat.moderation.service.ModerationOutboxService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit test suite for {@link ModerationService} (HU 4/2 / T03 & HU 4/3).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 4/2 / T03 - Moderation Service Full Pipeline Orchestration")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class ModerationServiceTest {

    @Mock
    private LocalModerationPipelineService pipelineService;

    @Mock
    private LlmModerationClient llmClient;

    @Mock
    private ChatModerationIncidentRepository incidentRepository;

    @Mock
    private ApprovedMessageCacheService cacheService;

    @Mock
    private ModerationOutboxService outboxService;

    private ModerationService moderationService;

    @BeforeEach
    void setUp() {
        moderationService = new ModerationService(
                pipelineService, llmClient, incidentRepository, cacheService, outboxService);
    }

    @Test
    @DisplayName("Should return PASS when local verdict is CACHE_HIT without calling LLM")
    void shouldPassWhenLocalVerdictIsCacheHit() {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("hola")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.CACHE_HIT, false, false, "hola", "hash1", null, null, 1
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "hola");

        assertEquals(ModerationVerdict.PASS, verdict);
        verify(llmClient, never()).evaluate(any());
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should return PASS when local verdict is ALLOWED without calling LLM")
    void shouldPassWhenLocalVerdictIsAllowed() {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("buenos dias")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.ALLOWED, false, false, "buenosdias", "hash2", null, null, 5
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "buenos dias");

        assertEquals(ModerationVerdict.PASS, verdict);
        verify(llmClient, never()).evaluate(any());
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should return BLOCKED and create incident when local verdict is BLOCKED_LOCAL")
    void shouldBlockAndCreateIncidentWhenLocalBlocked() {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("insulto")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.BLOCKED_LOCAL, true, false, "insulto", "hash3",
                "insulto", TermCategory.EXPLICIT, 10
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "insulto");
        moderationService.persistPendingIncident(messageId);

        assertEquals(ModerationVerdict.BLOCKED, verdict);
        verify(llmClient, never()).evaluate(any());

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(messageId, incident.getMessageId());
        assertEquals(ModerationSeverity.MEDIUM, incident.getSeverity());
        assertEquals("EXPLICIT", incident.getCategory());
        assertFalse(incident.isRetentionHold());
    }

    @Test
    @DisplayName("Should call LLM on SUSPECT, return PASS if LLM decides ALLOW, and not cache ALLOW in L1")
    void shouldCallLlmAndPassOnAllow() {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("sos boludo")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "sosboludo", "hash4",
                "boludo", TermCategory.SUSPECT, 12
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni", 45
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "sos boludo");

        assertEquals(ModerationVerdict.PASS, verdict);
        verify(cacheService, never()).markAsApproved(any());
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should call LLM on SUSPECT and return BLOCKED on MEDIUM severity")
    void shouldCallLlmAndBlockOnMedium() {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("sos un idiota")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "sosunidiota", "hash5",
                "idiota", TermCategory.SUSPECT, 15
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.BLOCK, LlmSeverity.MEDIUM, LlmCategory.OFFENSIVE,
                UUID.randomUUID(), "llama-guard", 60
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "sos un idiota");
        moderationService.persistPendingIncident(messageId);

        assertEquals(ModerationVerdict.BLOCKED, verdict);

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(messageId, incident.getMessageId());
        assertEquals(ModerationSeverity.MEDIUM, incident.getSeverity());
        assertEquals("OFFENSIVE", incident.getCategory());
        assertFalse(incident.isRetentionHold());
        verify(outboxService, never()).enqueueIncidentCreated(any(ModerationIncidentCreatedPayload.class));
    }

    @Test
    @DisplayName("Should persist incident across threads when called by messageId")
    void shouldPersistIncidentAcrossThreadsWhenCalledByMessageId() throws Exception {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("sos un idiota")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "sosunidiota", "hash5",
                "idiota", TermCategory.SUSPECT, 15
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.BLOCK, LlmSeverity.HIGH, LlmCategory.THREAT,
                UUID.randomUUID(), "llama-guard", 60
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "sos un idiota");
        assertEquals(ModerationVerdict.BLOCKED, verdict);

        Thread worker = new Thread(() -> moderationService.persistPendingIncident(messageId));
        worker.start();
        worker.join();

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(messageId, incident.getMessageId());
        assertEquals(ModerationSeverity.HIGH, incident.getSeverity());
        assertEquals("THREAT", incident.getCategory());
        assertTrue(incident.isRetentionHold());
    }

    @Test
    @DisplayName("Should call LLM on SUSPECT, set retention hold and enqueue outbox event on HIGH severity")
    void shouldCallLlmAndBlockWithRetentionOnHigh() {
        UUID messageId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();

        when(pipelineService.evaluate("te voy a matar")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "tevoyamatar", "hash6",
                "matar", TermCategory.SUSPECT, 14
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.BLOCK, LlmSeverity.HIGH, LlmCategory.THREAT,
                UUID.randomUUID(), "omni", 70
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, courseId.toString(), senderId.toString(), "te voy a matar", List.of()
        );
        moderationService.persistPendingIncident(messageId);

        assertEquals(ModerationVerdict.BLOCKED, verdict);

        ArgumentCaptor<ChatModerationIncident> captor =
                ArgumentCaptor.forClass(ChatModerationIncident.class);
        verify(incidentRepository).save(captor.capture());

        ChatModerationIncident incident = captor.getValue();
        assertEquals(messageId, incident.getMessageId());
        assertEquals(ModerationSeverity.HIGH, incident.getSeverity());
        assertEquals("THREAT", incident.getCategory());
        assertTrue(incident.isRetentionHold());

        ArgumentCaptor<ModerationIncidentCreatedPayload> payloadCaptor =
                ArgumentCaptor.forClass(ModerationIncidentCreatedPayload.class);
        verify(outboxService).enqueueIncidentCreated(payloadCaptor.capture());

        ModerationIncidentCreatedPayload payload = payloadCaptor.getValue();
        assertEquals(incident.getIncidentId(), payload.incidentId());
        assertEquals(messageId, payload.messageId());
        assertEquals(courseId, payload.courseId());
        assertEquals(senderId, payload.senderId());
        assertEquals("HIGH", payload.severity());
        assertEquals("THREAT", payload.category());
    }

    @Test
    @DisplayName("Should handle non-UUID cohort and sender safely on HIGH severity outbox enqueue")
    void shouldHandleNonUuidParametersSafelyOnHighSeverity() {
        UUID messageId = UUID.randomUUID();

        when(pipelineService.evaluate("amenaza")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "amenaza", "hash-am",
                "amenaza", TermCategory.SUSPECT, 14
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.BLOCK, LlmSeverity.HIGH, null,
                UUID.randomUUID(), "omni", 70
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, "invalid-course-uuid", "invalid-sender-uuid", "amenaza",
                (List<LlmModerationRequest.LlmContextItem>) null
        );
        moderationService.persistPendingIncident(messageId);

        assertEquals(ModerationVerdict.BLOCKED, verdict);
        ArgumentCaptor<ModerationIncidentCreatedPayload> fallbackCaptor =
                ArgumentCaptor.forClass(ModerationIncidentCreatedPayload.class);
        verify(outboxService).enqueueIncidentCreated(fallbackCaptor.capture());

        ModerationIncidentCreatedPayload fallbackPayload = fallbackCaptor.getValue();
        assertEquals(messageId, fallbackPayload.messageId());
        assertEquals(null, fallbackPayload.courseId());
        assertEquals(null, fallbackPayload.senderId());
        assertEquals("HIGH", fallbackPayload.severity());
        assertEquals("OTHER", fallbackPayload.category());
    }

    @Test
    @DisplayName("Should populate context items from ThreadContext when available")
    void shouldPopulateContextItemsFromThreadContext() {
        UUID messageId = UUID.randomUUID();
        UUID author1 = UUID.randomUUID();
        UUID author2 = UUID.randomUUID();
        UUID author3 = UUID.randomUUID();

        ContextMessage mMinusTwo = new ContextMessage(
                UUID.randomUUID(), author1, AuthorRole.STUDENT, "context -2", Instant.now());
        ContextMessage mMinusOne = new ContextMessage(
                UUID.randomUUID(), author2, AuthorRole.PROFESSOR, "context -1", Instant.now());
        ContextMessage mPlusOne = new ContextMessage(
                UUID.randomUUID(), author3, AuthorRole.STUDENT, "context +1", Instant.now());

        ThreadContext threadContext = new ThreadContext(
                Optional.of(mMinusTwo), Optional.of(mMinusOne), Optional.of(mPlusOne));

        when(pipelineService.evaluate("mensaje dudoso")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "mensajedudoso", "hash-ctx",
                "dudoso", TermCategory.SUSPECT, 14
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni", 50
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(
                messageId, "mensaje dudoso", threadContext
        );

        assertEquals(ModerationVerdict.PASS, verdict);

        ArgumentCaptor<LlmModerationRequest> reqCaptor =
                ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llmClient).evaluate(reqCaptor.capture());

        LlmModerationRequest request = reqCaptor.getValue();
        assertEquals(3, request.context().size());
        assertEquals(-2, request.context().get(0).position());
        assertEquals(author1.toString(), request.context().get(0).senderId());
        assertEquals("context -2", request.context().get(0).text());
        assertEquals(-1, request.context().get(1).position());
        assertEquals(1, request.context().get(2).position());
    }

    @Test
    @DisplayName("Should return DEFERRED when LLM responds with PENDING")
    void shouldReturnDeferredWhenLlmRespondsPending() {
        UUID messageId = UUID.randomUUID();
        when(pipelineService.evaluate("dudoso")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "dudoso", "hash7",
                "dudoso", TermCategory.SUSPECT, 11
        ));

        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.PENDING, null, null, null, null, 1500
        ));

        ModerationVerdict verdict = moderationService.moderateMessage(messageId, "dudoso");

        assertEquals(ModerationVerdict.DEFERRED, verdict);
        verify(incidentRepository, never()).save(any());
        verify(cacheService, never()).markAsApproved(any());
    }

    @Test
    @DisplayName("Should maintain backward compatibility for shouldBlock and evaluate")
    void shouldSupportLegacyMethods() {
        when(pipelineService.evaluate("clean")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.ALLOWED, false, false, "clean", "hash8", null, null, 2
        ));

        assertFalse(moderationService.shouldBlock("clean"));
        assertNotNull(moderationService.evaluate("clean"));
    }

    @Test
    @DisplayName("Should support overloaded constructor without outboxService")
    void shouldSupportConstructorWithoutOutboxService() {
        ModerationService serviceWithoutOutbox = new ModerationService(
                pipelineService, llmClient, incidentRepository, cacheService);
        assertNotNull(serviceWithoutOutbox);
    }

    @Test
    @DisplayName("Should truncate context items exceeding 512 characters")
    void shouldTruncateContextItemsExceeding512Chars() {
        UUID messageId = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        String longText = "a".repeat(600);

        ContextMessage mMinusOne = new ContextMessage(
                UUID.randomUUID(), author, AuthorRole.STUDENT, longText, Instant.now());
        ThreadContext threadContext = new ThreadContext(
                Optional.empty(), Optional.of(mMinusOne), Optional.empty());

        when(pipelineService.evaluate("mensaje dudoso")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "mensajedudoso", "hash-trunc",
                "dudoso", TermCategory.SUSPECT, 14
        ));
        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni", 50
        ));

        moderationService.moderateMessage(messageId, "mensaje dudoso", threadContext);

        ArgumentCaptor<LlmModerationRequest> reqCaptor =
                ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llmClient).evaluate(reqCaptor.capture());

        LlmModerationRequest request = reqCaptor.getValue();
        assertEquals(1, request.context().size());
        assertEquals(512, request.context().get(0).text().length());
        assertEquals(longText.substring(0, 512), request.context().get(0).text());
    }

    @Test
    @DisplayName("Should omit context items when text or author is blank or null")
    void shouldOmitContextItemsWhenTextOrAuthorIsBlankOrNull() {
        UUID messageId = UUID.randomUUID();

        ContextMessage blankText = new ContextMessage(
                UUID.randomUUID(), UUID.randomUUID(), AuthorRole.STUDENT, "   ", Instant.now());
        ContextMessage nullAuthor = new ContextMessage(
                UUID.randomUUID(), null, AuthorRole.STUDENT, "valid text", Instant.now());
        ThreadContext threadContext = new ThreadContext(
                Optional.of(blankText), Optional.of(nullAuthor), Optional.empty());

        when(pipelineService.evaluate("mensaje dudoso")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "mensajedudoso", "hash-blank",
                "dudoso", TermCategory.SUSPECT, 14
        ));
        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni", 50
        ));

        moderationService.moderateMessage(messageId, "mensaje dudoso", threadContext);

        ArgumentCaptor<LlmModerationRequest> reqCaptor =
                ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llmClient).evaluate(reqCaptor.capture());

        LlmModerationRequest request = reqCaptor.getValue();
        assertTrue(request.context().isEmpty());
    }

    @Test
    @DisplayName("Should use safe senderId fallback when senderId is blank or null")
    void shouldUseSafeSenderIdFallbackWhenMissingOrBlank() {
        UUID messageId = UUID.randomUUID();

        when(pipelineService.evaluate("mensaje dudoso")).thenReturn(new LocalModerationVerdict(
                LocalFilterStatus.SUSPECT, false, true, "mensajedudoso", "hash-fallback",
                "dudoso", TermCategory.SUSPECT, 14
        ));
        when(llmClient.evaluate(any())).thenReturn(new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "omni", 50
        ));

        moderationService.moderateMessage(messageId, "cohort-1", "", "mensaje dudoso", ThreadContext.empty());

        ArgumentCaptor<LlmModerationRequest> reqCaptor =
                ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llmClient).evaluate(reqCaptor.capture());

        LlmModerationRequest request = reqCaptor.getValue();
        assertEquals(messageId.toString(), request.senderId());
        assertEquals("cohort-1", request.courseCohortId());
    }
}

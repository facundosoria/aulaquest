package com.utn.socialnotifications.chat.incident.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.live.ChatMessageModeratedEvent;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadContextProvider;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.model.LlmCategory;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.service.LlmModerationClient;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The AI review of a reported message: what it blocks, what it releases and what it closes. */
class IncidentAiReviewServiceTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatIncidentRepository incidents = mock(ChatIncidentRepository.class);
    private final ThreadContextProvider contexts = mock(ThreadContextProvider.class);
    private final LlmModerationClient llm = mock(LlmModerationClient.class);
    private final ChatDelivery delivery = mock(ChatDelivery.class);
    private final ChatOutboxWriter outbox = mock(ChatOutboxWriter.class);

    private final UUID messageId = UUID.randomUUID();
    private final UUID channelId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();

    private IncidentAiReviewService service;

    private ChatMessage message;

    @BeforeEach
    void setUp() {
        service = new IncidentAiReviewService(messages, incidents, contexts, llm, delivery, outbox);
        message = message(null);
        when(messages.findById(messageId)).thenReturn(Optional.of(message));
        when(contexts.contextFor(any(), any(), any())).thenReturn(ThreadContext.empty());
    }

    @Test
    void withoutAClientNothingIsReviewed() {
        new IncidentAiReviewService(messages, incidents, contexts, null, delivery, outbox)
                .reviewAsync(messageId, channelId, courseId);

        verifyNoInteractions(messages, incidents, delivery, outbox);
    }

    @Test
    void aMessageThatIsGoneIsSkipped() {
        when(messages.findById(messageId)).thenReturn(Optional.empty());

        service.reviewAsync(messageId, channelId, courseId);

        verifyNoInteractions(llm, incidents, delivery, outbox);
    }

    @Test
    void noAnswerLeavesTheIncidentsOpen() {
        when(llm.evaluate(any())).thenReturn(null);

        service.reviewAsync(messageId, channelId, courseId);

        verify(messages, never()).save(any());
        verifyNoInteractions(incidents, delivery);
    }

    @Test
    void aPendingFallbackVerdictKeepsTheMessageInReviewAndTheIncidentsOpen() {
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.PENDING, null, null));

        service.reviewAsync(messageId, channelId, courseId);

        assertThat(message.getModerationStatus()).isNotEqualTo(ModerationStatus.ALLOWED);
        verify(messages, never()).save(any());
        verifyNoInteractions(incidents, delivery, outbox);
    }

    @Test
    void aFailingClientLeavesTheIncidentsOpen() {
        when(llm.evaluate(any())).thenThrow(new IllegalStateException("down"));

        service.reviewAsync(messageId, channelId, courseId);

        verify(messages, never()).save(any());
        verifyNoInteractions(incidents, delivery);
    }

    @Test
    void anAllowReleasesTheMessageAndClosesTheIncidentsWithoutViolation() {
        final ChatIncident open = incident();
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.ALLOW, null, null));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(messageId, ChatIncidentReason.USER_REPORT,
                ChatIncidentStatus.ABIERTO)).thenReturn(List.of(open));

        service.reviewAsync(messageId, channelId, courseId);

        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.ALLOWED);
        assertThat(message.getPublishedAt()).isEqualTo(AT);
        verify(messages).save(message);
        final ArgumentCaptor<ChatMessageModeratedEvent> event = ArgumentCaptor.forClass(ChatMessageModeratedEvent.class);
        verify(delivery).broadcastModerated(eq(channelId), event.capture());
        assertThat(event.getValue().messageId()).isEqualTo(messageId);
        assertThat(open.getStatus()).isNotEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(open.getResolvedBy()).isEqualTo(IncidentAiReviewService.SYSTEM_AI_RESOLVER);
        assertThat(open.getResolutionNotes()).isEqualTo(IncidentAiReviewService.NOTES_NO_VIOLATION);
        assertThat(open.getSeverity()).isNull();
        verify(incidents).saveAll(List.of(open));
        verifyNoInteractions(outbox);
    }

    @Test
    void aLowSeverityIsTreatedAsAnAllowAndAnAlreadyPublishedMessageKeepsItsDate() {
        final Instant published = AT.plusSeconds(5);
        final ChatMessage shown = message(published);
        when(messages.findById(messageId)).thenReturn(Optional.of(shown));
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.ALLOW, LlmSeverity.LOW, LlmCategory.OFFENSIVE));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of());

        service.reviewAsync(messageId, channelId, courseId);

        assertThat(shown.getModerationStatus()).isEqualTo(ModerationStatus.ALLOWED);
        assertThat(shown.getPublishedAt()).isEqualTo(published);
        verify(incidents, never()).saveAll(anyList());
    }

    @Test
    void aMediumSeverityBlocksAndRecordsTheSeverityWithoutAnAlert() {
        final ChatIncident open = incident();
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.BLOCK, LlmSeverity.MEDIUM, LlmCategory.OFFENSIVE));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of(open));

        service.reviewAsync(messageId, channelId, courseId);

        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.BLOCKED);
        assertThat(message.getPublishedAt()).isEqualTo(AT);
        verify(delivery).broadcastModerated(eq(channelId), any());
        assertThat(open.getSeverity()).isEqualTo(ModerationSeverity.MEDIUM);
        assertThat(open.getResolutionNotes()).contains("MEDIUM");
        verifyNoInteractions(outbox);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aHighSeverityAlsoRaisesAnAlertWithItsCategory() {
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.BLOCK, LlmSeverity.HIGH, LlmCategory.THREAT));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of());

        service.reviewAsync(messageId, channelId, courseId);

        final ArgumentCaptor<Object> envelope = ArgumentCaptor.forClass(Object.class);
        verify(outbox).enqueue(any(), eq(ReportMessageUseCase.EVENT_TYPE_MODERATION_INCIDENT_CREATED),
                eq(ReportMessageUseCase.AGGREGATE_CHAT_INCIDENT), eq(messageId), envelope.capture());
        final Map<String, Object> payload = (Map<String, Object>) ((Map<String, Object>) envelope.getValue())
                .get("payload");
        assertThat(payload).containsEntry("severity", "HIGH").containsEntry("category", "THREAT")
                .containsEntry("course_id", courseId.toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aHighSeverityWithoutCategoryIsReportedAsReported() {
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.BLOCK, LlmSeverity.HIGH, null));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of());

        service.reviewAsync(messageId, channelId, courseId);

        final ArgumentCaptor<Object> envelope = ArgumentCaptor.forClass(Object.class);
        verify(outbox).enqueue(any(), any(), any(), any(), envelope.capture());
        assertThat((Map<String, Object>) ((Map<String, Object>) envelope.getValue()).get("payload"))
                .containsEntry("category", "REPORTED");
    }

    @Test
    void withoutDeliveryOrOutboxAHighSeverityStillBlocks() {
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.BLOCK, LlmSeverity.HIGH, LlmCategory.THREAT));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of());

        new IncidentAiReviewService(messages, incidents, contexts, llm, null, null)
                .reviewAsync(messageId, channelId, courseId);

        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.BLOCKED);
        verifyNoInteractions(delivery, outbox);
    }

    @Test
    void aBlockWithNullSeverityDefaultsToMediumAndStillBlocks() {
        final ChatIncident open = incident();
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.BLOCK, null, null));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of(open));

        service.reviewAsync(messageId, channelId, courseId);

        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.BLOCKED);
        assertThat(open.getSeverity()).isEqualTo(ModerationSeverity.MEDIUM);
        verify(delivery).broadcastModerated(eq(channelId), any());
    }

    @Test
    void withoutDeliveryAnAllowStillReleases() {
        when(llm.evaluate(any())).thenReturn(response(LlmDecision.ALLOW, null, null));
        when(incidents.findByOriginMessageIdAndReasonAndStatus(any(), any(), any())).thenReturn(List.of());

        new IncidentAiReviewService(messages, incidents, contexts, llm, null, null)
                .reviewAsync(messageId, channelId, courseId);

        assertThat(message.getModerationStatus()).isEqualTo(ModerationStatus.ALLOWED);
    }

    @Test
    void theRequestCarriesTheThreadAroundTheMessageTruncated() {
        final UUID before = UUID.randomUUID();
        final UUID after = UUID.randomUUID();
        final String longText = "x".repeat(600);
        when(contexts.contextFor(any(), any(), any())).thenReturn(new ThreadContext(
                Optional.of(context(before, "dos antes")),
                Optional.of(context(before, longText)),
                Optional.of(context(after, "después"))));
        when(llm.evaluate(any())).thenReturn(null);

        service.reviewAsync(messageId, channelId, null);

        final ArgumentCaptor<LlmModerationRequest> request = ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llm).evaluate(request.capture());
        assertThat(request.getValue().courseCohortId()).isNull();
        assertThat(request.getValue().context()).hasSize(3);
        assertThat(request.getValue().context().get(0).position()).isEqualTo(-2);
        assertThat(request.getValue().context().get(1).text()).hasSize(512);
        assertThat(request.getValue().context().get(2).position()).isEqualTo(1);
    }

    @Test
    void contextLinesWithoutAuthorOrTextAreLeftOut() {
        when(contexts.contextFor(any(), any(), any())).thenReturn(new ThreadContext(
                Optional.of(context(null, "sin autor")),
                Optional.of(context(UUID.randomUUID(), null)),
                Optional.of(context(null, null))));
        when(llm.evaluate(any())).thenReturn(null);

        service.reviewAsync(messageId, channelId, courseId);

        final ArgumentCaptor<LlmModerationRequest> request = ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llm).evaluate(request.capture());
        assertThat(request.getValue().courseCohortId()).isEqualTo(courseId.toString());
        assertThat(request.getValue().context()).isEmpty();
    }

    @Test
    void aMissingContextSendsNone() {
        when(contexts.contextFor(any(), any(), any())).thenReturn(null);
        when(llm.evaluate(any())).thenReturn(null);

        service.reviewAsync(messageId, channelId, courseId);

        final ArgumentCaptor<LlmModerationRequest> request = ArgumentCaptor.forClass(LlmModerationRequest.class);
        verify(llm).evaluate(request.capture());
        assertThat(request.getValue().context()).isEmpty();
    }

    private ChatMessage message(final Instant publishedAt) {
        return ChatMessage.builder()
                .id(messageId)
                .channelId(channelId)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content("Mensaje reportado")
                .retentionClass(RetentionClass.SOCIAL)
                .moderationStatus(ModerationStatus.PENDING)
                .publishedAt(publishedAt)
                .createdAt(AT)
                .build();
    }

    private ChatIncident incident() {
        return ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withOriginMessageId(messageId)
                .withReporterId(UUID.randomUUID())
                .withReason(ChatIncidentReason.USER_REPORT)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withReportReason(ReportReason.HARASSMENT)
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOpenedAt(AT)
                .build();
    }

    private static ContextMessage context(final UUID author, final String content) {
        return new ContextMessage(UUID.randomUUID(), author, AuthorRole.STUDENT, content, AT);
    }

    private static LlmModerationResponse response(final LlmDecision decision, final LlmSeverity severity,
                                                  final LlmCategory category) {
        return new LlmModerationResponse(decision, severity, category, UUID.randomUUID(), "test", 1L);
    }
}

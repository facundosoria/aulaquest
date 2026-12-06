package com.utn.socialnotifications.chat.incident.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentMessage;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.IncidentMessageRole;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for {@link IncidentRetentionService} (HU 5/3 - T02, RF-CHT-14, RSK-12).
 */
@SpringBootTest
@Transactional
@DisplayName("IncidentRetentionService Integration Tests (HU 5/3 - T02)")
class IncidentRetentionServiceIntegrationTest {

    @Autowired
    private IncidentRetentionService retentionService;

    @Autowired
    private ChatIncidentRepository incidentRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    private UUID channelId;
    private UUID courseId;

    @BeforeEach
    void setUp() {
        channelId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, "incident-retention-test-channel"));
    }

    @Test
    @DisplayName("HIGH severity moderation block creates open incident and retains origin and immediate context")
    void highSeverityModerationBlockRetainsOriginAndContext() {
        final ChatMessage prev = createAndSaveMessage("Previous friendly message", RetentionClass.SOCIAL);
        final ChatMessage origin = createAndSaveMessage("Threatening text", RetentionClass.SOCIAL);
        final ChatMessage next = createAndSaveMessage("Following message", RetentionClass.SOCIAL);

        final ThreadContext context = ThreadContext.of(
                List.of(new ContextMessage(prev.getId(), prev.getAuthorId(), AuthorRole.STUDENT, prev.getContent(), prev.getCreatedAt())),
                new ContextMessage(next.getId(), next.getAuthorId(), AuthorRole.STUDENT, next.getContent(), next.getCreatedAt())
        );

        final Optional<ChatIncident> outcome = retentionService.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.HIGH, context);

        assertThat(outcome).isPresent();
        final ChatIncident incident = outcome.get();
        assertThat(incident.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(incident.getReason()).isEqualTo(ChatIncidentReason.MODERATION_BLOCK);
        assertThat(incident.getSeverity()).isEqualTo(ModerationSeverity.HIGH);
        assertThat(incident.getCourseId()).isEqualTo(courseId);
        assertThat(incident.getChannelId()).isEqualTo(channelId);
        assertThat(incident.getOriginMessageId()).isEqualTo(origin.getId());

        final List<ChatIncidentMessage> retained = incident.getRetainedMessages();
        assertThat(retained).hasSize(3);
        assertThat(retained).anyMatch(m -> m.getMessageId().equals(origin.getId()) && m.getRole() == IncidentMessageRole.ORIGIN);
        assertThat(retained).anyMatch(m -> m.getMessageId().equals(prev.getId()) && m.getRole() == IncidentMessageRole.PREVIOUS_CONTEXT);
        assertThat(retained).anyMatch(m -> m.getMessageId().equals(next.getId()) && m.getRole() == IncidentMessageRole.NEXT_CONTEXT);

        // Verify database state: all 3 messages are marked retained_by_incident = true
        final ChatMessage reloadedOrigin = messageRepository.findById(origin.getId()).orElseThrow();
        final ChatMessage reloadedPrev = messageRepository.findById(prev.getId()).orElseThrow();
        final ChatMessage reloadedNext = messageRepository.findById(next.getId()).orElseThrow();
        assertThat(reloadedOrigin.isRetainedByIncident()).isTrue();
        assertThat(reloadedPrev.isRetainedByIncident()).isTrue();
        assertThat(reloadedNext.isRetainedByIncident()).isTrue();
    }

    @Test
    @DisplayName("MEDIUM severity moderation block creates open incident with MEDIUM severity")
    void mediumSeverityModerationBlockRetainsOriginAndContext() {
        final ChatMessage prev = createAndSaveMessage("Previous message", RetentionClass.SOCIAL);
        final ChatMessage origin = createAndSaveMessage("Harassment text", RetentionClass.SOCIAL);

        final ThreadContext context = new ThreadContext(
                Optional.empty(),
                Optional.of(new ContextMessage(prev.getId(), prev.getAuthorId(), AuthorRole.STUDENT, prev.getContent(), prev.getCreatedAt())),
                Optional.empty()
        );

        final Optional<ChatIncident> outcome = retentionService.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.MEDIUM, context);

        assertThat(outcome).isPresent();
        final ChatIncident incident = outcome.get();
        assertThat(incident.getSeverity()).isEqualTo(ModerationSeverity.MEDIUM);
        assertThat(incident.getRetainedMessages()).hasSize(2);

        final ChatMessage reloadedOrigin = messageRepository.findById(origin.getId()).orElseThrow();
        final ChatMessage reloadedPrev = messageRepository.findById(prev.getId()).orElseThrow();
        assertThat(reloadedOrigin.isRetainedByIncident()).isTrue();
        assertThat(reloadedPrev.isRetainedByIncident()).isTrue();
    }

    @Test
    @DisplayName("LOW severity does not create incident and does not retain messages (BR-02)")
    void lowSeverityDoesNotCreateIncident() {
        final ChatMessage origin = createAndSaveMessage("Minor text", RetentionClass.SOCIAL);
        final ThreadContext context = ThreadContext.empty();

        final Optional<ChatIncident> outcome = retentionService.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.LOW, context);

        assertThat(outcome).isEmpty();
        assertThat(incidentRepository.findByOriginMessageId(origin.getId())).isEmpty();
        final ChatMessage reloaded = messageRepository.findById(origin.getId()).orElseThrow();
        assertThat(reloaded.isRetainedByIncident()).isFalse();
    }

    @Test
    @DisplayName("Message without context retains only origin without error (BR-03)")
    void isolatedMessageRetainsOnlyOrigin() {
        final ChatMessage origin = createAndSaveMessage("Isolated bad message", RetentionClass.SOCIAL);

        final Optional<ChatIncident> outcome = retentionService.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.HIGH, ThreadContext.empty());

        assertThat(outcome).isPresent();
        final ChatIncident incident = outcome.get();
        assertThat(incident.getRetainedMessages()).hasSize(1);
        assertThat(incident.getRetainedMessages().getFirst().getRole()).isEqualTo(IncidentMessageRole.ORIGIN);

        final ChatMessage reloaded = messageRepository.findById(origin.getId()).orElseThrow();
        assertThat(reloaded.isRetainedByIncident()).isTrue();
    }

    @Test
    @DisplayName("Academic message blocked does not trigger social incident retention (BR-04)")
    void academicMessageBlockedDoesNotTriggerIncident() {
        final ChatMessage origin = createAndSaveMessage("Academic channel message", RetentionClass.ACADEMIC);

        final Optional<ChatIncident> outcome = retentionService.retainOnModerationBlock(
                origin, courseId, ModerationSeverity.HIGH, ThreadContext.empty());

        assertThat(outcome).isEmpty();
        assertThat(incidentRepository.findByOriginMessageId(origin.getId())).isEmpty();
    }

    private ChatMessage createAndSaveMessage(final String content, final RetentionClass retentionClass) {
        final ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channelId)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content(content)
                .moderationStatus(ModerationStatus.ALLOWED)
                .retentionClass(retentionClass)
                .createdAt(Instant.now())
                .build();
        return messageRepository.saveAndFlush(message);
    }
}

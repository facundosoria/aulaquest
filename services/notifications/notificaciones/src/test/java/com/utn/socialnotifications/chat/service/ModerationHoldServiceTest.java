package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.moderation.dto.ModerationIncidentCreatedPayload;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationExpiry;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationExpiryRepository;
import com.utn.socialnotifications.chat.moderation.service.ModerationOutboxService;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ModerationHoldServiceTest {

    private ChatMessageRepository messageRepository;
    private ChatModerationExpiryRepository expiryRepository;
    private ChatMessageEventPublisher publisher;
    private ModerationHoldService service;

    @BeforeEach
    void setUp() {
        messageRepository = mock(ChatMessageRepository.class);
        expiryRepository = mock(ChatModerationExpiryRepository.class);
        publisher = mock(ChatMessageEventPublisher.class);
        service = new ModerationHoldService(messageRepository, expiryRepository, publisher, Duration.ofHours(1));
    }

    @Test
    void allowedVerdictPublishesPendingMessage() {
        ChatMessage message = pendingMessage(Instant.now());
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(expiryRepository.existsById(message.getId())).thenReturn(false);

        service.resolve(message.getId(), ModerationStatus.ALLOWED);

        assertEquals(ModerationStatus.ALLOWED, message.getModerationStatus());
        verify(messageRepository).save(message);
        verify(publisher).publish(message);
    }

    @Test
    void blockedVerdictDoesNotPublish() {
        ChatMessage message = pendingMessage(Instant.now());
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(expiryRepository.existsById(message.getId())).thenReturn(false);

        service.resolve(message.getId(), ModerationStatus.BLOCKED);

        assertEquals(ModerationStatus.BLOCKED, message.getModerationStatus());
        verify(messageRepository).save(message);
        verify(publisher, never()).publish(message);
    }

    @Test
    void lateVerdictForExpiredHoldIsIgnored() {
        ChatMessage message = pendingMessage(Instant.now());
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(expiryRepository.existsById(message.getId())).thenReturn(true);

        service.resolve(message.getId(), ModerationStatus.ALLOWED);

        assertEquals(ModerationStatus.PENDING, message.getModerationStatus());
        verify(messageRepository, never()).save(message);
        verify(publisher, never()).publish(message);
    }

    @Test
    void verdictAfterTtlRegistersExpiryAndDoesNotPublish() {
        ChatMessage message = pendingMessage(Instant.now().minus(Duration.ofHours(2)));
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(expiryRepository.existsById(message.getId())).thenReturn(false);

        service.resolve(message.getId(), ModerationStatus.ALLOWED);

        assertEquals(ModerationStatus.BLOCKED, message.getModerationStatus());
        verify(messageRepository).save(message);
        verify(publisher, never()).publish(message);
        verify(publisher).publishBlocked(message);
        verify(expiryRepository).save(org.mockito.ArgumentMatchers.any(ChatModerationExpiry.class));
    }

    @Test
    void expireOverdueRegistersOnlyUnregisteredHolds() {
        ChatMessage first = pendingMessage(Instant.now().minus(Duration.ofHours(2)));
        ChatMessage second = pendingMessage(Instant.now().minus(Duration.ofHours(2)));
        when(messageRepository.findByModerationStatusAndCreatedAtBefore(
                org.mockito.ArgumentMatchers.eq(ModerationStatus.PENDING),
                org.mockito.ArgumentMatchers.any(Instant.class))).thenReturn(List.of(first, second));
        when(expiryRepository.existsById(first.getId())).thenReturn(false);
        when(expiryRepository.existsById(second.getId())).thenReturn(true);

        int expired = service.expireOverdue();

        assertEquals(1, expired);
        ArgumentCaptor<ChatModerationExpiry> captor = ArgumentCaptor.forClass(ChatModerationExpiry.class);
        verify(expiryRepository).save(captor.capture());
        assertEquals(first.getId(), captor.getValue().getMessageId());
    }

    @Test
    void resolveBlockedWithAlertEnqueuesOutboxEvent() {
        ChatMessage message = pendingMessage(Instant.now());
        ChatChannelRepository channelRepo = mock(ChatChannelRepository.class);
        ModerationOutboxService outboxService = mock(ModerationOutboxService.class);
        ModerationHoldService serviceWithAlert = new ModerationHoldService(
                messageRepository, expiryRepository, publisher, Duration.ofHours(1),
                channelRepo, outboxService);

        UUID courseId = UUID.randomUUID();
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getCourseId()).thenReturn(courseId);
        when(channelRepo.findById(message.getChannelId())).thenReturn(Optional.of(channel));
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(expiryRepository.existsById(message.getId())).thenReturn(false);

        UUID incidentId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();

        serviceWithAlert.resolveBlockedWithAlert(message.getId(), incidentId, "THREAT", decisionId);

        assertEquals(ModerationStatus.BLOCKED, message.getModerationStatus());
        verify(outboxService).enqueueIncidentCreated(new ModerationIncidentCreatedPayload(
                incidentId, message.getId(), message.getChannelId(),
                courseId, message.getAuthorId(), "HIGH", "THREAT", decisionId));
    }

    private static ChatMessage pendingMessage(final Instant createdAt) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(UUID.randomUUID())
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content("hola")
                .moderationStatus(ModerationStatus.PENDING)
                .createdAt(createdAt)
                .build();
    }
}

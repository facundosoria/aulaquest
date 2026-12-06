package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.message.SendMessageUseCase;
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
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates deferred publication while moderation is pending.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ModerationHoldService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ModerationHoldService.class);

    /** Stored messages. */
    private final ChatMessageRepository messageRepository;

    /** Expired holds. */
    private final ChatModerationExpiryRepository expiryRepository;

    /** Publisher that re-applies recipient rules at publish time. */
    private final ChatMessageEventPublisher publisher;

    /** How long a pending publication may wait. */
    private final Duration holdTtl;

    /** Channel repository for course lookup during high severity alerts. */
    private final ChatChannelRepository channelRepository;

    /** Outbox service for emitting high severity incident events. */
    private final ModerationOutboxService outboxService;

    /** Send path deferred APIs; null in unit tests that wire this service by hand. */
    private final SendMessageUseCase sendMessageUseCase;

    /**
     * Creates the service with all dependencies.
     *
     * @param messages message repository.
     * @param expiries expiry repository.
     * @param eventPublisher chat event publisher.
     * @param ttl pending hold lifetime.
     * @param channelRepo channel repository.
     * @param outboxSvc moderation outbox service.
     * @param sendUseCase send-path deferred APIs, optional.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ModerationHoldService(
            final ChatMessageRepository messages,
            final ChatModerationExpiryRepository expiries,
            final ChatMessageEventPublisher eventPublisher,
            @Value("${app.chat.moderation.hold-ttl:PT25H}") final Duration ttl,
            final ChatChannelRepository channelRepo,
            final ModerationOutboxService outboxSvc,
            @Autowired(required = false) @Lazy final SendMessageUseCase sendUseCase) {
        this.messageRepository = messages;
        this.expiryRepository = expiries;
        this.publisher = eventPublisher;
        this.holdTtl = ttl;
        this.channelRepository = channelRepo;
        this.outboxService = outboxSvc;
        this.sendMessageUseCase = sendUseCase;
    }

    /**
     * Creates the service without channel and outbox dependencies.
     *
     * @param messages message repository.
     * @param expiries expiry repository.
     * @param eventPublisher chat event publisher.
     * @param ttl pending hold lifetime.
     */
    public ModerationHoldService(final ChatMessageRepository messages,
                                 final ChatModerationExpiryRepository expiries,
                                 final ChatMessageEventPublisher eventPublisher,
                                 final Duration ttl) {
        this(messages, expiries, eventPublisher, ttl, null, null, null);
    }

    /**
     * Creates the service with channel and outbox dependencies and no send-path wiring.
     *
     * @param messages message repository.
     * @param expiries expiry repository.
     * @param eventPublisher chat event publisher.
     * @param ttl pending hold lifetime.
     * @param channelRepo channel repository.
     * @param outboxSvc moderation outbox service.
     */
    public ModerationHoldService(final ChatMessageRepository messages,
                                 final ChatModerationExpiryRepository expiries,
                                 final ChatMessageEventPublisher eventPublisher,
                                 final Duration ttl,
                                 final ChatChannelRepository channelRepo,
                                 final ModerationOutboxService outboxSvc) {
        this(messages, expiries, eventPublisher, ttl, channelRepo, outboxSvc, null);
    }

    /**
     * Applies a deferred moderation verdict.
     *
     * @param messageId message identifier.
     * @param verdict resolved moderation verdict.
     */
    @Transactional
    public void resolve(final UUID messageId, final ModerationStatus verdict) {
        if (verdict != ModerationStatus.ALLOWED && verdict != ModerationStatus.BLOCKED) {
            LOGGER.warn("Ignoring unsupported moderation verdict {} for message {}", verdict, messageId);
            return;
        }
        messageRepository.findById(messageId).ifPresentOrElse(
                message -> resolveStored(message, verdict, Instant.now()),
                () -> LOGGER.warn("Ignoring moderation verdict for unknown message {}", messageId));
    }

    /**
     * Applies BLOCKED verdict and enqueues high severity incident alert to outbox.
     *
     * @param messageId message identifier.
     * @param incidentId unique incident identifier.
     * @param category incident category.
     * @param decisionId LLM decision identifier.
     */
    @Transactional
    public void resolveBlockedWithAlert(
            final UUID messageId,
            final UUID incidentId,
            final String category,
            final UUID decisionId) {
        resolve(messageId, ModerationStatus.BLOCKED);
        if (outboxService != null) {
            messageRepository.findById(messageId).ifPresent(message -> {
                final UUID courseId = channelRepository != null
                        ? channelRepository.findById(message.getChannelId())
                                .map(ChatChannel::getCourseId)
                                .orElse(null)
                        : null;
                outboxService.enqueueIncidentCreated(new ModerationIncidentCreatedPayload(
                        incidentId,
                        message.getId(),
                        message.getChannelId(),
                        courseId,
                        message.getAuthorId(),
                        "HIGH",
                        category,
                        decisionId));
            });
        }
    }

    /**
     * Expires every pending hold older than the configured TTL.
     *
     * @return number of holds registered as expired.
     */
    @Transactional
    public int expireOverdue() {
        final Instant now = Instant.now();
        final Instant cutoff = now.minus(holdTtl);
        final List<ChatMessage> overdue = messageRepository.findByModerationStatusAndCreatedAtBefore(
                ModerationStatus.PENDING, cutoff);
        int expired = 0;
        for (ChatMessage message : overdue) {
            if (message.getPublishedAt() != null) {
                continue;
            }
            failClosed(message);
            if (registerExpiry(message.getId(), now)) {
                expired++;
            }
        }
        return expired;
    }

    private void resolveStored(final ChatMessage message, final ModerationStatus verdict, final Instant now) {
        if (message.getModerationStatus() != ModerationStatus.PENDING) {
            LOGGER.debug("Ignoring moderation verdict for message {} already in status {}",
                    message.getId(), message.getModerationStatus());
            return;
        }
        if (expiryRepository.existsById(message.getId())) {
            LOGGER.warn("Ignoring late moderation verdict for expired message {}", message.getId());
            return;
        }
        if (!message.getCreatedAt().plus(holdTtl).isAfter(now)) {
            failClosed(message);
            registerExpiry(message.getId(), now);
            LOGGER.warn("Discarded expired moderation hold for message {}", message.getId());
            return;
        }

        if (sendMessageUseCase != null) {
            if (verdict == ModerationStatus.ALLOWED) {
                sendMessageUseCase.applyDeferredAllowed(message.getId());
            } else {
                sendMessageUseCase.applyDeferredBlocked(message.getId(), false);
            }
            return;
        }
        message.applyModeration(verdict);
        if (verdict == ModerationStatus.ALLOWED) {
            message.markPublished(now);
        }
        messageRepository.save(message);
        if (verdict == ModerationStatus.ALLOWED) {
            publisher.publish(message);
        } else if (message.getPublishedAt() != null) {
            publisher.publishBlocked(message);
        }
    }

    private void failClosed(final ChatMessage message) {
        if (message.getModerationStatus() != ModerationStatus.PENDING) {
            return;
        }
        if (sendMessageUseCase != null) {
            sendMessageUseCase.expireDeferred(message.getId());
            return;
        }
        message.applyModeration(ModerationStatus.BLOCKED);
        messageRepository.save(message);
        publisher.publishBlocked(message);
    }

    private boolean registerExpiry(final UUID messageId, final Instant expiredAt) {
        if (expiryRepository.existsById(messageId)) {
            return false;
        }
        expiryRepository.save(new ChatModerationExpiry(messageId, expiredAt));
        LOGGER.warn("Moderation hold expired for message {}", messageId);
        return true;
    }
}

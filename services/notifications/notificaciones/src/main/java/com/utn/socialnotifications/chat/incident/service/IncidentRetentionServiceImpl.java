package com.utn.socialnotifications.chat.incident.service;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.IncidentMessageRole;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link IncidentRetentionService} (HU 5/3 - T02, RF-CHT-14, RSK-12).
 */
@Service
@Transactional
@SuppressWarnings({"PMD.CommentSize", "PMD.LawOfDemeter", "checkstyle:DesignForExtension"})
public class IncidentRetentionServiceImpl implements IncidentRetentionService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(IncidentRetentionServiceImpl.class);

    /** Repository for chat incidents. */
    private final ChatIncidentRepository incidentRepository;

    /** Repository for chat messages. */
    private final ChatMessageRepository messageRepository;

    /**
     * Constructs the service with required repositories.
     *
     * @param incidentRepo chat incident repository.
     * @param messageRepo chat message repository.
     */
    @Autowired
    public IncidentRetentionServiceImpl(
            final ChatIncidentRepository incidentRepo,
            final ChatMessageRepository messageRepo) {
        this.incidentRepository = Objects.requireNonNull(incidentRepo, "incidentRepository must not be null");
        this.messageRepository = Objects.requireNonNull(messageRepo, "messageRepository must not be null");
    }

    @Override
    public Optional<ChatIncident> retainOnModerationBlock(
            final ChatMessage origin,
            final UUID courseId,
            final ModerationSeverity severity,
            final ThreadContext threadContext) {
        if (origin == null || courseId == null) {
            return Optional.empty();
        }

        // BR-04: Only social chat is affected; academic channels are already under general academic retention.
        if (origin.getRetentionClass() != RetentionClass.SOCIAL) {
            return Optional.empty();
        }

        // BR-02: Only severity MEDIUM or HIGH triggers retention. LOW does not create incident.
        if (severity != ModerationSeverity.MEDIUM && severity != ModerationSeverity.HIGH) {
            return Optional.empty();
        }

        // Idempotency: Deduplication in the send pipeline is primarily enforced by client_message_id.
        // In addition, if an open moderation incident already exists for this origin message, return it safely.
        final Optional<ChatIncident> existing = incidentRepository.findByOriginMessageId(origin.getId()).stream()
                .filter(i -> i.getReason() == ChatIncidentReason.MODERATION_BLOCK && i.getStatus() == ChatIncidentStatus.ABIERTO)
                .findFirst();
        if (existing.isPresent()) {
            return existing;
        }

        final ChatIncident incident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withCourseId(courseId)
                .withChannelId(origin.getChannelId())
                .withOriginMessageId(origin.getId())
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .withSeverity(severity)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withOpenedAt(Instant.now())
                .build();

        final Set<UUID> retainedIds = attachMessagesAndSyncRetention(incident, origin.getId(), threadContext);

        final ChatIncident saved = incidentRepository.save(incident);
        messageRepository.updateRetainedByIncident(retainedIds, true);

        LOGGER.info("Created moderation block incident {} for message {} (severity={}, retainedCount={})",
                saved.getId(), origin.getId(), severity, retainedIds.size());

        return Optional.of(saved);
    }

    @Override
    public ChatIncident retainOnUserReport(
            final ChatMessage origin,
            final UUID courseId,
            final UUID reporterId,
            final com.utn.socialnotifications.chat.incident.model.ReportReason reportReason,
            final String comment,
            final ThreadContext threadContext) {
        Objects.requireNonNull(origin, "origin must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(reporterId, "reporterId must not be null");
        Objects.requireNonNull(reportReason, "reportReason must not be null");

        final ChatIncident incident = ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withCourseId(courseId)
                .withChannelId(origin.getChannelId())
                .withOriginMessageId(origin.getId())
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withReportReason(reportReason)
                .withReportComment(comment)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withOpenedAt(Instant.now())
                .build();

        final Set<UUID> retainedIds = attachMessagesAndSyncRetention(incident, origin.getId(), threadContext);

        final ChatIncident saved = incidentRepository.save(incident);
        messageRepository.updateRetainedByIncident(retainedIds, true);

        // BR-04: The reporter comment is treated as sensitive data and NEVER logged.
        LOGGER.info("Created user report incident {} for message {} (reason={}, retainedCount={})",
                saved.getId(), origin.getId(), reportReason, retainedIds.size());

        return saved;
    }

    private Set<UUID> attachMessagesAndSyncRetention(
            final ChatIncident incident,
            final UUID originId,
            final ThreadContext threadContext) {
        final Set<UUID> retainedIds = new LinkedHashSet<>();
        incident.addRetainedMessage(originId, IncidentMessageRole.ORIGIN);
        retainedIds.add(originId);

        if (threadContext != null) {
            threadContext.minusOne().ifPresent(prev -> {
                if (prev.id() != null && !retainedIds.contains(prev.id())) {
                    incident.addRetainedMessage(prev.id(), IncidentMessageRole.PREVIOUS_CONTEXT);
                    retainedIds.add(prev.id());
                }
            });
            threadContext.plusOne().ifPresent(next -> {
                if (next.id() != null && !retainedIds.contains(next.id())) {
                    incident.addRetainedMessage(next.id(), IncidentMessageRole.NEXT_CONTEXT);
                    retainedIds.add(next.id());
                }
            });
        }
        return retainedIds;
    }
}

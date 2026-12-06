package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationProcessedEvent;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationProcessedEventRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the moderation incident rows: the one place that creates, updates and queries them.
 *
 * <p>It exists so the Kafka listener and the backoffice controller stop holding the repository
 * themselves. A listener that saves and a controller that queries both sit in the transport layer,
 * which the architecture rules keep free of repository access so that the write path has a single
 * owner that can be reasoned about.</p>
 *
 * <p>The two recording paths stay separate on purpose. A deferred block carries a retention hold
 * and the decision that produced it, while an expiry only routes the message to manual review:
 * folding them into one call would overwrite the hold and the decision id of an incident that
 * already had them.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChatModerationIncidentService {

    /** Incident rows. */
    private final ChatModerationIncidentRepository incidentRepository;

    /** Channel memberships, to tell whether a docente teaches a course. */
    private final ChatChannelMemberRepository memberRepository;

    /** Idempotency store for the chat moderation consumer. */
    private final ChatModerationProcessedEventRepository processedEventRepository;

    /**
     * Creates the service with idempotency repository.
     *
     * @param repository incident repository.
     * @param members channel membership repository.
     * @param processedEvents idempotency repository.
     */
    @Autowired
    public ChatModerationIncidentService(final ChatModerationIncidentRepository repository,
                                         final ChatChannelMemberRepository members,
                                         final ChatModerationProcessedEventRepository processedEvents) {
        this.incidentRepository = Objects.requireNonNull(repository);
        this.memberRepository = Objects.requireNonNull(members);
        this.processedEventRepository = processedEvents;
    }

    /**
     * Creates the service without an idempotency repository for backward compatibility.
     *
     * @param repository incident repository.
     * @param members channel membership repository.
     */
    public ChatModerationIncidentService(final ChatModerationIncidentRepository repository,
                                         final ChatChannelMemberRepository members) {
        this(repository, members, null);
    }

    /**
     * Answers whether a moderation event was already processed.
     *
     * @param eventId event identifier.
     * @return true when the event was already processed.
     */
    @Transactional(readOnly = true)
    public boolean isEventProcessed(final UUID eventId) {
        return eventId != null && processedEventRepository != null
                && processedEventRepository.existsByEventId(eventId);
    }

    /**
     * Marks a moderation event as processed for consumer idempotency.
     *
     * @param eventId event identifier.
     */
    @Transactional
    public void markEventProcessed(final UUID eventId) {
        if (eventId != null && processedEventRepository != null) {
            processedEventRepository.save(new ChatModerationProcessedEvent(eventId, Instant.now()));
        }
    }

    /**
     * Records the verdict of a deferred block, creating the incident when the message has none.
     *
     * @param messageId message the verdict applies to.
     * @param severity severity the verdict carries.
     * @param category category the verdict reported.
     * @param retentionHold true to keep the message out of any purge.
     * @param decisionId decision that produced the verdict.
     * @return the stored incident.
     */
    @Transactional
    public ChatModerationIncident recordDeferredBlock(final UUID messageId,
                                                      final ModerationSeverity severity,
                                                      final String category,
                                                      final boolean retentionHold,
                                                      final UUID decisionId) {
        final ChatModerationIncident incident = findOrCreate(messageId);
        incident.setStatus(IncidentStatus.PENDING);
        incident.setSeverity(severity);
        incident.setCategory(category);
        incident.setRetentionHold(retentionHold);
        incident.setDecisionId(decisionId);
        incident.setUpdatedAt(Instant.now());
        return incidentRepository.save(incident);
    }

    /**
     * Routes a message whose verdict never arrived to manual review.
     *
     * @param messageId message that expired in the queue.
     * @param category category that marks the expiry.
     * @return the stored incident.
     */
    @Transactional
    public ChatModerationIncident recordExpired(final UUID messageId, final String category) {
        final ChatModerationIncident incident = findOrCreate(messageId);
        incident.setStatus(IncidentStatus.PENDING);
        incident.setSeverity(ModerationSeverity.MEDIUM);
        incident.setCategory(category);
        incident.setUpdatedAt(Instant.now());
        return incidentRepository.save(incident);
    }

    /**
     * Queries the incidents of one organization, optionally narrowed by course, status and severity.
     * An incident of another organization never matches, whatever the course asked for. A docente
     * reads only the course they teach; only an ADMIN may list the whole organization.
     *
     * @param organizationId organization of the caller; the only one whose incidents are returned.
     * @param caller identifier of the caller.
     * @param admin whether the caller holds the ADMIN role.
     * @param courseId course to filter by, or null for every course of the organization (ADMIN only).
     * @param status status to filter by, or null for every status.
     * @param severity severity to filter by, or null for every severity.
     * @param pageable page to return.
     * @return the matching page.
     */
    @Transactional(readOnly = true)
    public Page<ChatModerationIncident> query(final UUID organizationId, final UUID caller, final boolean admin,
                                              final UUID courseId, final IncidentStatus status,
                                              final ModerationSeverity severity,
                                              final Pageable pageable) {
        if (!admin && (courseId == null || !memberRepository.isTeacherOfCourse(caller, courseId))) {
            throw new ChannelAccessDeniedException();
        }
        Specification<ChatModerationIncident> scope =
                (root, query, builder) -> builder.equal(root.get("organizationId"), organizationId);
        if (courseId != null) {
            scope = scope.and((root, query, builder) -> builder.equal(root.get("courseId"), courseId));
        }
        if (status != null) {
            scope = scope.and((root, query, builder) -> builder.equal(root.get("status"), status));
        }
        if (severity != null) {
            scope = scope.and((root, query, builder) -> builder.equal(root.get("severity"), severity));
        }
        return incidentRepository.findAll(scope, pageable);
    }

    /**
     * Finds the incident of a message, or builds a fresh one for it.
     *
     * @param messageId message identifier.
     * @return the existing incident, or a new unsaved one.
     */
    private ChatModerationIncident findOrCreate(final UUID messageId) {
        return incidentRepository.findByMessageId(messageId)
                .orElseGet(() -> ChatModerationIncident.builder()
                        .withIncidentId(UUID.randomUUID())
                        .withMessageId(messageId)
                        .withCreatedAt(Instant.now())
                        .build());
    }
}

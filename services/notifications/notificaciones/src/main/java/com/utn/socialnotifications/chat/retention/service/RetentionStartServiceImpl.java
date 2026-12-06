package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionStartedPayload;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.CourseRetentionProcessedEvent;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.CourseRetentionProcessedEventRepository;
import java.time.Instant;
import java.time.Period;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link RetentionStartService} (HU 5/2 - T03).
 *
 * <p>Resolves academic docente channels for archived courses, applies retention records,
 * marks messages under protection, and publishes {@code chat.retention.started} domain events.
 * Guarantees idempotency via {@link CourseRetentionProcessedEventRepository}.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveImports", "PMD.AvoidInstantiatingObjectsInLoops",
        "PMD.CognitiveComplexity", "checkstyle:ParameterNumber"})
public class RetentionStartServiceImpl implements RetentionStartService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionStartServiceImpl.class);

    /** Processed event repository for idempotency tracking. */
    private final CourseRetentionProcessedEventRepository processedEvents;

    /** Chat channel repository. */
    private final ChatChannelRepository channelRepository;

    /** Chat channel member repository. */
    private final ChatChannelMemberRepository memberRepository;

    /** Course membership projection repository. */
    private final CourseMembershipProjectionRepository courseMembershipRepository;

    /** Channel retention repository. */
    private final ChannelRetentionRepository channelRetentionRepository;

    /** Chat message repository. */
    private final ChatMessageRepository messageRepository;

    /** Retention policy provider for PAR-16 duration. */
    private final RetentionPolicyProvider policyProvider;

    /** Calculator for expiration dates. */
    private final RetentionExpirationCalculator expirationCalculator;

    /** Producer for chat.retention.started Kafka events. */
    private final ChatRetentionEventProducer eventProducer;

    /**
     * Primary constructor with all dependencies.
     *
     * @param eventRepo processed events repository for idempotency.
     * @param chanRepo channel repository.
     * @param membRepo channel member repository.
     * @param projRepo course membership projection repository.
     * @param retRepo channel retention repository.
     * @param msgRepo chat message repository.
     * @param provider retention policy provider.
     * @param calculator expiration calculator.
     * @param producer retention event producer.
     */
    public RetentionStartServiceImpl(
            final CourseRetentionProcessedEventRepository eventRepo,
            final ChatChannelRepository chanRepo,
            final ChatChannelMemberRepository membRepo,
            final CourseMembershipProjectionRepository projRepo,
            final ChannelRetentionRepository retRepo,
            final ChatMessageRepository msgRepo,
            final RetentionPolicyProvider provider,
            final RetentionExpirationCalculator calculator,
            final ChatRetentionEventProducer producer) {
        this.processedEvents = Objects.requireNonNull(eventRepo, "eventRepo must not be null");
        this.channelRepository = Objects.requireNonNull(chanRepo, "chanRepo must not be null");
        this.memberRepository = Objects.requireNonNull(membRepo, "membRepo must not be null");
        this.courseMembershipRepository = Objects.requireNonNull(projRepo, "projRepo must not be null");
        this.channelRetentionRepository = Objects.requireNonNull(retRepo, "retRepo must not be null");
        this.messageRepository = Objects.requireNonNull(msgRepo, "msgRepo must not be null");
        this.policyProvider = Objects.requireNonNull(provider, "provider must not be null");
        this.expirationCalculator = Objects.requireNonNull(calculator, "calculator must not be null");
        this.eventProducer = Objects.requireNonNull(producer, "producer must not be null");
    }

    @Override
    @Transactional
    public void startRetentionForCourse(final UUID eventId, final UUID courseId, final Instant archivedAt) {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(archivedAt, "archivedAt must not be null");

        if (processedEvents.existsById(eventId)) {
            LOGGER.info("Retention start event {} for course {} already processed. Skipping.",
                    eventId, courseId);
            return;
        }

        final List<ChatChannel> channels = channelRepository.findByCourseId(courseId);
        if (channels == null || channels.isEmpty()) {
            LOGGER.info("Course {} has no channels; retention start finished cleanly (BR-03).", courseId);
            processedEvents.save(new CourseRetentionProcessedEvent(eventId, courseId, Instant.now()));
            return;
        }

        final UUID organizationId = owningOrganization(channels, courseId);
        final Period period = policyProvider.retentionPeriod(organizationId);
        final String periodString = period.toString();
        final Instant expiresAt = expirationCalculator.calculateExpiration(archivedAt, period);

        int retainedChannelsCount = 0;
        int retainedAiMessagesCount = 0;
        for (final ChatChannel channel : channels) {
            // Apply retention to AI interactions in this channel (HU 5/4 - T02, RF-CHT-08, RF-IA-02)
            retainedAiMessagesCount += messageRepository.assignAiRetentionUntil(channel.getId(), expiresAt);
            channel.markArchived(archivedAt);
            channelRepository.save(channel);

            if (isSocialChannel(channel)) {
                LOGGER.debug("Skipping social channel {} under academic retention record creation (BR-01)", channel.getId());
                continue;
            }

            final ChannelRetentionType channelType = resolveDocenteChannelType(channel, courseId);
            if (channelType == null) {
                LOGGER.debug("Channel {} is not a docente channel; skipping retention start", channel.getId());
                continue;
            }

            if (!channelRetentionRepository.existsById(channel.getId())) {
                final ChannelRetention retention = new ChannelRetention(
                        channel.getId(),
                        courseId,
                        channelType,
                        archivedAt,
                        expiresAt,
                        periodString,
                        RetentionClass.ACADEMIC
                );
                channelRetentionRepository.save(retention);
                messageRepository.markChannelMessagesRetained(channel.getId());

                final ChatRetentionStartedPayload payload = new ChatRetentionStartedPayload(
                        channel.getId(),
                        courseId,
                        channelType,
                        archivedAt,
                        archivedAt,
                        expiresAt,
                        RetentionStatus.VIGENTE,
                        periodString,
                        null,
                        null
                );
                eventProducer.publishRetentionStarted(payload);
                retainedChannelsCount++;
            }
        }

        processedEvents.save(new CourseRetentionProcessedEvent(eventId, courseId, Instant.now()));
        LOGGER.info("Retention successfully started for course {}: {} academic channels retained, {} AI messages preserved",
                courseId, retainedChannelsCount, retainedAiMessagesCount);
    }

    /**
     * Resolves the organization that owns the course from its channels. Every channel of a course belongs
     * to the same organization; a mixed set is corrupt data and is refused instead of guessed.
     *
     * @param channels channels of the course.
     * @param courseId course identifier, used in the failure message.
     * @return the organization shared by every channel.
     */
    private static UUID owningOrganization(final List<ChatChannel> channels, final UUID courseId) {
        final List<UUID> organizations = channels.stream().map(ChatChannel::getOrganizationId).distinct().toList();
        if (organizations.size() != 1) {
            throw new IllegalStateException("Channels of course " + courseId
                    + " do not belong to exactly one organization: " + organizations);
        }
        return organizations.get(0);
    }

    /**
     * Checks if a channel is social and therefore untouched by academic retention (BR-01).
     *
     * @param channel candidate channel.
     * @return true if social.
     */
    private boolean isSocialChannel(final ChatChannel channel) {
        return channel.getRoomKind() == RoomKind.GROUP
                || channel.getRoomKind() == RoomKind.STUDENT_PAIR;
    }

    /**
     * Determines whether a channel is a docente channel and returns its retention type.
     *
     * @param channel candidate channel.
     * @param courseId associated course identifier.
     * @return {@link ChannelRetentionType#STUDENT_TEACHER}, {@link ChannelRetentionType#TEACHER_TEACHER},
     *         or null if not a docente channel.
     */
    private ChannelRetentionType resolveDocenteChannelType(final ChatChannel channel, final UUID courseId) {
        if (channel.getRoomKind() == RoomKind.STUDENT_TEACHER) {
            return ChannelRetentionType.STUDENT_TEACHER;
        }

        final List<ChatChannelMember> members = memberRepository.findByChannelIdAndLeftAtIsNull(channel.getId());
        if (members == null || members.isEmpty()) {
            return (channel.getArchiveEffect() == ArchiveEffect.RETAIN_UNDER_REGIME)
                    ? ChannelRetentionType.STUDENT_TEACHER : null;
        }

        final ChannelRetentionType memberDerivedType = resolveTypeFromMembers(members, courseId);
        if (memberDerivedType != null) {
            return memberDerivedType;
        }

        if (channel.getArchiveEffect() == ArchiveEffect.RETAIN_UNDER_REGIME) {
            return ChannelRetentionType.STUDENT_TEACHER;
        }
        return null;
    }

    /**
     * Infers the retention type from the participant roles of the channel members.
     *
     * @param members channel members.
     * @param courseId associated course identifier.
     * @return docente retention type, or null.
     */
    private ChannelRetentionType resolveTypeFromMembers(final List<ChatChannelMember> members, final UUID courseId) {
        boolean hasStudent = false;
        boolean hasProfessor = false;
        boolean allProfessors = true;

        for (final ChatChannelMember member : members) {
            final ParticipantRole role = resolveMemberRole(member, courseId);
            if (role == ParticipantRole.PROFESSOR) {
                hasProfessor = true;
            } else if (role == ParticipantRole.STUDENT) {
                hasStudent = true;
                allProfessors = false;
            } else {
                allProfessors = false;
            }
        }

        if (allProfessors && hasProfessor) {
            return ChannelRetentionType.TEACHER_TEACHER;
        }
        if (hasStudent && hasProfessor) {
            return ChannelRetentionType.STUDENT_TEACHER;
        }
        return null;
    }

    /**
     * Resolves the role of a channel member, checking the membership projection as fallback.
     *
     * @param member channel member.
     * @param courseId associated course identifier.
     * @return resolved participant role, or null.
     */
    private ParticipantRole resolveMemberRole(final ChatChannelMember member, final UUID courseId) {
        if (member.getMemberRole() != null) {
            return member.getMemberRole();
        }
        final Optional<CourseMembershipProjection> projection =
                courseMembershipRepository.findByCourseIdAndUserId(courseId, member.getUserId());
        return projection.map(CourseMembershipProjection::getRole).orElse(null);
    }
}

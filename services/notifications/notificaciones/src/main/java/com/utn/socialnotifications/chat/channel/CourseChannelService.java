package com.utn.socialnotifications.chat.channel;

import com.utn.socialnotifications.chat.audio.AudioAttachmentResponse;
import com.utn.socialnotifications.chat.audio.ChatAudioAttachment;
import com.utn.socialnotifications.chat.audio.ChatAudioAttachmentRepository;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageCitation;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.message.clear.ChatRoomClearMark;
import com.utn.socialnotifications.chat.message.clear.ChatRoomClearMarkRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageCitationRepository;
import com.utn.socialnotifications.chat.dto.ChatCitation;
import com.utn.socialnotifications.chat.poll.ChatPollResponse;
import com.utn.socialnotifications.chat.poll.ChatPollService;
import com.utn.socialnotifications.chat.retention.service.RetentionAccessService;
import com.utn.socialnotifications.common.security.NotificationPermissionChecker;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the course group channel (HU3/1, T06; HU 5/4, T02): metadata and paginated history.
 *
 * <p>Both require an active membership: an unknown channel is a 404, and a known one asked for by a
 * non-member is a 403, never an empty page that would leak that the channel exists.
 * When a channel's course is archived, AI retention messages are hidden from students and visible
 * only to ADMIN and authorized professors with retention_until (HU 5/4 - T02).</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveImports", "checkstyle:ParameterNumber"})
public class CourseChannelService {

    /** Channels. */
    private final ChatChannelRepository channelRepository;

    /** Memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Messages. */
    private final ChatMessageRepository messageRepository;

    /** Retention access service (optional for backward compatibility). */
    private final RetentionAccessService retentionAccessService;

    /** People each message mentions (HU3/16); optional for backward compatibility. */
    private final ChatMessageMentionRepository mentionRepository;

    /** Course membership projection repository for professor role validation. */
    private final CourseMembershipProjectionRepository courseMembershipRepository;

    /** Course projection repository for course archive state checking. */
    private final CourseProjectionRepository courseProjectionRepository;

    /** Personal clear marks for conversation history filtering (HU-10 T02). */
    private final ChatRoomClearMarkRepository clearMarkRepository;

    /** Citations attached to generated answers; optional for backward compatibility. */
    private final ChatMessageCitationRepository citationRepository;

    /** Poll snapshots for the history; optional for backward compatibility. */
    private ChatPollService pollService;

    /** Audio attachments for the history; optional for backward compatibility. */
    private ChatAudioAttachmentRepository audioRepository;

    /** Conditional permissions used for retained history and poll voter details. */
    private NotificationPermissionChecker permissionChecker;

    /** Reports, to mark the lines the caller already reported; optional for backward compatibility. */
    private ChatIncidentRepository incidentRepository;

    /**
     * Creates the service with default retention access.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param messages message repository.
     */
    public CourseChannelService(final ChatChannelRepository channels,
                                final ChatChannelMemberRepository members,
                                final ChatMessageRepository messages) {
        this(channels, members, messages, null, null, null, null, null, null);
    }

    /**
     * Creates the service without mentions.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param messages message repository.
     * @param retentionService retention access service.
     */
    public CourseChannelService(final ChatChannelRepository channels,
                                final ChatChannelMemberRepository members,
                                final ChatMessageRepository messages,
                                final RetentionAccessService retentionService) {
        this(channels, members, messages, retentionService, null, null, null, null, null);
    }

    /**
     * Backward-compatible constructor with mentions.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param messages message repository.
     * @param retentionService retention access service.
     * @param mentions people each message mentions.
     */
    public CourseChannelService(final ChatChannelRepository channels,
                                final ChatChannelMemberRepository members,
                                final ChatMessageRepository messages,
                                final RetentionAccessService retentionService,
                                final ChatMessageMentionRepository mentions) {
        this(channels, members, messages, retentionService, mentions, null, null, null, null);
    }

    /**
     * Creates the service with all dependencies.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param messages message repository.
     * @param retentionService retention access service.
     * @param mentions people each message mentions.
     * @param courseMemberships course membership projection repository.
     * @param courseProjections course projection repository.
     * @param clearMarks personal clear marks (HU-10 T02).
     * @param citations citations attached to generated answers.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public CourseChannelService(final ChatChannelRepository channels,
                                final ChatChannelMemberRepository members,
                                final ChatMessageRepository messages,
                                final RetentionAccessService retentionService,
                                @Autowired(required = false) final ChatMessageMentionRepository mentions,
                                @Autowired(required = false) final CourseMembershipProjectionRepository courseMemberships,
                                @Autowired(required = false) final CourseProjectionRepository courseProjections,
                                @Autowired(required = false) final ChatRoomClearMarkRepository clearMarks,
                                @Autowired(required = false) final ChatMessageCitationRepository citations) {
        this.channelRepository = channels;
        this.memberRepository = members;
        this.messageRepository = messages;
        this.retentionAccessService = retentionService;
        this.mentionRepository = mentions;
        this.courseMembershipRepository = courseMemberships;
        this.courseProjectionRepository = courseProjections;
        this.clearMarkRepository = clearMarks;
        this.citationRepository = citations;
    }

    /**
     * Wires poll snapshots into the history without breaking the existing constructors.
     *
     * @param chatPollService poll read service.
     */
    @Autowired(required = false)
    public void setPollService(final ChatPollService chatPollService) {
        this.pollService = chatPollService;
    }

    /**
     * Wires audio metadata into the history without breaking the existing constructors.
     *
     * @param attachmentRepository audio attachments.
     */
    @Autowired(required = false)
    public void setAudioRepository(final ChatAudioAttachmentRepository attachmentRepository) {
        this.audioRepository = attachmentRepository;
    }

    /**
     * Wires the permission evaluator used by conditional person access.
     *
     * @param checker permission checker.
     */
    @Autowired(required = false)
    public void setPermissionChecker(final NotificationPermissionChecker checker) {
        this.permissionChecker = checker;
    }

    /**
     * Wires the reports into the history so a reload keeps the reported mark of the reporter.
     *
     * @param incidents chat incident repository.
     */
    @Autowired(required = false)
    public void setIncidentRepository(final ChatIncidentRepository incidents) {
        this.incidentRepository = incidents;
    }

    /**
     * Returns the metadata of a course's group channel.
     *
     * @param courseId course (cohort) identifier.
     * @param userId caller identifier.
     * @return the channel metadata.
     * @throws ConversationNotFoundException when the course has no channel yet.
     * @throws ChannelAccessDeniedException when the caller is not a member.
     */
    @Transactional(readOnly = true)
    public CourseChannelResponse metadata(final UUID courseId, final UUID userId) {
        final ChatChannel channel = channelRepository.findByPairKey(ConversationKeys.group(courseId))
                .orElseThrow(ConversationNotFoundException::new);
        requireMember(channel, userId);
        final List<CourseChannelMemberResponse> members = new ArrayList<>();
        for (final ChatChannelMember member : memberRepository.findByChannelIdAndLeftAtIsNull(channel.getId())) {
            members.add(new CourseChannelMemberResponse(member.getUserId(), member.getMemberRole()));
        }
        return new CourseChannelResponse(channel.getId(), channel.getCourseId(), channel.getType(),
                channel.getStatus(), members);
    }

    /**
     * Returns a page of a channel's history, newest first.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param cursor only messages older than this timestamp, null for the first page.
     * @param size page size.
     * @return the page.
     * @throws ConversationNotFoundException when the channel does not exist.
     * @throws ChannelAccessDeniedException when the caller is not a member.
     */
    @Transactional
    public ChannelMessagePage history(final UUID channelId, final UUID userId, final Instant cursor, final int size) {
        return history(channelId, userId, null, cursor, size);
    }

    /**
     * Returns a page of a channel's history with roles awareness for retained channels and archived courses (HU 5/4 - T02).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param userRoles roles held by the caller.
     * @param cursor only messages older than this timestamp, null for the first page.
     * @param size page size.
     * @return the page.
     * @throws ConversationNotFoundException when the channel does not exist.
     * @throws ChannelAccessDeniedException when the caller is not authorized.
     */
    @Transactional
    public ChannelMessagePage history(final UUID channelId, final UUID userId, final String userRoles,
                                      final Instant cursor, final int size) {
        final ChatChannel channel = channelRepository.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);

        final boolean retained = retentionAccessService != null && retentionAccessService.isChannelRetained(channelId);
        final boolean admin = hasRetainedHistoryPermission();
        final boolean authorizedProf = isAuthorizedProfessor(channel, userId);
        final boolean courseArchived = isArchived(channel);

        final List<ChatMessage> messages;
        Instant clearedAt = null;

        if (retained) {
            retentionAccessService.validateAndAuditHistoryAccess(channelId, userId, userRoles);
            messages = messageRepository.findRetainedHistoryPage(channelId, cursor, Limit.of(size));
        } else if (courseArchived && (admin || authorizedProf)) {
            if (retentionAccessService != null) {
                retentionAccessService.validateAndAuditHistoryAccess(channelId, userId, userRoles);
            }
            messages = messageRepository.findRetainedHistoryPage(channelId, cursor, Limit.of(size));
        } else {
            requireMember(channel, userId);
            if (courseArchived) {
                messages = messageRepository.findHistoryPageWithoutAi(channelId, userId, cursor, Limit.of(size));
            } else {
                clearedAt = clearMarkRepository != null
                        ? clearMarkRepository.findByUserIdAndChannelId(userId, channelId)
                                .map(ChatRoomClearMark::getClearedAt)
                                .orElse(null)
                        : null;
                if (clearedAt != null) {
                    messages = messageRepository.findHistoryPageFiltered(channelId, userId, clearedAt, cursor, Limit.of(size));
                } else {
                    messages = messageRepository.findHistoryPage(channelId, userId, cursor, Limit.of(size));
                }
            }
        }
        return clearedAt != null ? page(messages, clearedAt, userId)
                : page(messages, null, userId);
    }

    /**
     * Returns the lines around one message, newest first: up to half the page older than it, the
     * message, and the rest newer (HU3/16).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param userRoles roles held by the caller.
     * @param messageId message to centre the page on.
     * @param size page size, the message included.
     * @return the page.
     * @throws ConversationNotFoundException when the channel does not exist.
     * @throws ChannelAccessDeniedException when the caller may not read the channel.
     * @throws ChannelMessageNotFoundException when the message is not a visible line of the channel.
     */
    @Transactional
    public ChannelMessagePage around(final UUID channelId, final UUID userId, final String userRoles,
                                     final UUID messageId, final int size) {
        final ChatChannel channel = channelRepository.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);
        final boolean retained = retentionAccessService != null && retentionAccessService.isChannelRetained(channelId);
        final boolean admin = hasRetainedHistoryPermission();
        final boolean authorizedProf = isAuthorizedProfessor(channel, userId);
        final boolean courseArchived = isArchived(channel);

        if (retained) {
            retentionAccessService.validateAndAuditHistoryAccess(channelId, userId, userRoles);
        } else if (courseArchived && (admin || authorizedProf)) {
            if (retentionAccessService != null) {
                retentionAccessService.validateAndAuditHistoryAccess(channelId, userId, userRoles);
            }
        } else {
            requireMember(channel, userId);
        }
        final ChatMessage anchor = messageRepository.findById(messageId)
                .filter(message -> channelId.equals(message.getChannelId()) && message.isVisibleTo(userId))
                .orElseThrow(ChannelMessageNotFoundException::new);

        if (courseArchived && !admin && !authorizedProf && anchor.getRetentionClass() == RetentionClass.AI) {
            throw new ChannelMessageNotFoundException();
        }

        final boolean privileged = retained || (courseArchived && (admin || authorizedProf));
        final Instant clearedAt = !privileged && clearMarkRepository != null
                ? clearMarkRepository.findByUserIdAndChannelId(userId, channelId)
                        .map(ChatRoomClearMark::getClearedAt).orElse(null)
                : null;
        if (clearedAt != null && !anchor.getCreatedAt().isAfter(clearedAt)) {
            throw new ChannelMessageNotFoundException();
        }
        final int older = (size - 1) / 2;
        final int newer = size - 1 - older;
        final Instant at = anchor.getCreatedAt();
        final List<ChatMessage> lines = new ArrayList<>();
        if (newer > 0) {
            lines.addAll((privileged
                    ? messageRepository.findRetainedHistoryPageAfter(channelId, at, Limit.of(newer))
                    : messageRepository.findHistoryPageAfter(channelId, userId, at, Limit.of(newer))).reversed());
        }
        lines.add(anchor);
        if (older > 0) {
            if (!privileged && clearedAt != null) {
                lines.addAll(messageRepository.findHistoryPageBeforeFiltered(
                        channelId, userId, clearedAt, at, Limit.of(older)));
            } else {
                lines.addAll(privileged
                        ? messageRepository.findRetainedHistoryPageBefore(channelId, at, Limit.of(older))
                        : messageRepository.findHistoryPageBefore(channelId, userId, at, Limit.of(older)));
            }
        }
        return page(lines, clearedAt, userId);
    }

    /**
     * Turns newest-first messages into a page. Parent previews whose timestamp is at or before
     * {@code clearedAt} are hidden: a cleared conversation must not surface content from before the mark
     * through a quote preview (HU-10 T02, decision: option A).
     *
     * @param messages messages, newest first.
     * @param clearedAt lower bound of the caller's visible history; null when no mark exists.
     * @param userId caller, for polls.
     * @return the page, whose cursor is the oldest message's timestamp.
     */
    private ChannelMessagePage page(final List<ChatMessage> messages, final Instant clearedAt, final UUID userId) {
        final Map<UUID, List<UUID>> mentioned = mentionRepository == null
                ? Map.of()
                : mentionRepository.mentionedUserIdsByMessage(messages.stream().map(ChatMessage::getId).toList());
        final Map<UUID, ChatMessage> parents = parentsOf(messages);
        final Map<UUID, List<ChatCitation>> citationsByMessage = citationsOf(messages);
        final Map<UUID, ChatPollResponse> pollsByMessage = pollService == null
                ? Map.of()
                : pollService.byMessageIds(messages.stream().map(ChatMessage::getId).toList(), userId,
                        canReadPollVoters());
        final Map<UUID, AudioAttachmentResponse> audioByMessage = new LinkedHashMap<>();
        if (audioRepository != null && !messages.isEmpty()) {
            for (ChatAudioAttachment attachment : audioRepository.findByMessageIdIn(
                    messages.stream().map(ChatMessage::getId).toList())) {
                audioByMessage.put(attachment.getMessageId(), AudioAttachmentResponse.of(attachment));
            }
        }
        final Set<UUID> reportedByCaller = reportedBy(userId, messages);
        final List<ChannelMessageResponse> items = new ArrayList<>();
        for (final ChatMessage message : messages) {
            final List<ChatCitation> citations = citationsByMessage.getOrDefault(message.getId(), List.of());
            final ChatPollResponse poll = pollsByMessage.get(message.getId());
            final AudioAttachmentResponse audio = audioByMessage.get(message.getId());
            final String kind = poll != null ? "POLL" : audio != null ? "AUDIO" : "TEXT";
            items.add(new ChannelMessageResponse(message.getId(), message.getAuthorId(), message.getAuthorRole(),
                    message.getAuthorType(), message.visibleContent(), message.getCreatedAt(),
                    mentioned.getOrDefault(message.getId(), List.of()),
                    message.getRetentionUntil(), ReplyReference.of(message, parentOf(message, parents, clearedAt)),
                    citations, kind, poll, audio, message.isBroadcast(), moderationOf(message),
                    reportedByCaller.contains(message.getId())));
        }
        final Instant nextCursor = messages.isEmpty() ? null : messages.get(messages.size() - 1).getCreatedAt();
        return new ChannelMessagePage(items, nextCursor);
    }

    /**
     * Moderation state the room sees on a published line: in review after a report, or taken down.
     * An unpublished hold belongs to its author alone and is not a state of the room.
     *
     * @param message stored message.
     * @return {@code PENDING}, {@code BLOCKED}, or null when the line stands.
     */
    private static String moderationOf(final ChatMessage message) {
        if (message.getPublishedAt() == null) {
            return null;
        }
        final ModerationStatus status = message.getModerationStatus();
        return status == ModerationStatus.PENDING || status == ModerationStatus.BLOCKED ? status.name() : null;
    }

    /**
     * Which lines of the page the caller reported.
     *
     * @param userId caller identifier.
     * @param messages lines of the page.
     * @return identifiers of the reported lines; empty when reports are not wired.
     */
    private Set<UUID> reportedBy(final UUID userId, final List<ChatMessage> messages) {
        if (incidentRepository == null || messages.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(incidentRepository.findReportedMessageIds(userId,
                messages.stream().map(ChatMessage::getId).toList()));
    }

    private Map<UUID, List<ChatCitation>> citationsOf(final List<ChatMessage> messages) {
        if (citationRepository == null || messages.isEmpty()) {
            return Map.of();
        }
        return citationRepository.findByMessageIdInOrderByMessageIdAscPositionAsc(
                        messages.stream().map(ChatMessage::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(ChatMessageCitation::getMessageId,
                        Collectors.mapping(citation -> new ChatCitation(citation.getDocumentId(),
                                citation.getDocumentName(), citation.getPageNumber(), citation.getChunkIndex(),
                                citation.getExcerpt()), Collectors.toList())));
    }

    /**
     * Reads, in one query, the messages the page answers.
     *
     * @param messages lines of the page.
     * @return the parents by identifier; empty when no line is a reply.
     */
    private Map<UUID, ChatMessage> parentsOf(final List<ChatMessage> messages) {
        final List<UUID> ids = messages.stream().map(ChatMessage::getParentMessageId)
                .filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return messageRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(ChatMessage::getId, parent -> parent));
    }

    /**
     * The parent a line answers, read for the page. Returns null when the parent is before the
     * caller's clear mark so cleared content never leaks through a quote preview (HU-10 decision A).
     *
     * @param message line of the page.
     * @param parents parents read for the page.
     * @param clearedAt caller's clear mark; null when no mark exists.
     * @return the parent, or null when the line answers nothing, its parent is gone, or it is cleared.
     */
    private static ChatMessage parentOf(final ChatMessage message, final Map<UUID, ChatMessage> parents,
                                        final Instant clearedAt) {
        if (message.getParentMessageId() == null) {
            return null;
        }
        final ChatMessage parent = parents.get(message.getParentMessageId());
        if (parent == null) {
            return null;
        }
        if (clearedAt != null && !parent.getCreatedAt().isAfter(clearedAt)) {
            return null;
        }
        return parent;
    }

    /**
     * Requires the caller to be an active member of the channel.
     *
     * @param channel channel, already known to exist.
     * @param userId caller identifier.
     */
    private void requireMember(final ChatChannel channel, final UUID userId) {
        if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channel.getId(), userId)) {
            throw new ChannelAccessDeniedException();
        }
    }

    private boolean isArchived(final ChatChannel channel) {
        if (channel.isArchived()) {
            return true;
        }
        if (channel.getCourseId() != null && courseProjectionRepository != null) {
            return courseProjectionRepository.findById(channel.getCourseId())
                    .map(p -> p.getStatus() == CourseStatus.ARCHIVED)
                    .orElse(false);
        }
        return false;
    }

    private boolean hasRetainedHistoryPermission() {
        return permissionChecker != null
                && permissionChecker.hasPermission("notifications.retention.read", "ADMIN");
    }

    private boolean canReadPollVoters() {
        return permissionChecker != null && permissionChecker.hasPermission(
                "notifications.poll-voters.read", "ADMIN", "PROFESSOR", "TEACHER");
    }

    private boolean isAuthorizedProfessor(final ChatChannel channel, final UUID userId) {
        if (channel.getCourseId() == null || courseMembershipRepository == null) {
            return false;
        }
        return courseMembershipRepository.findByCourseIdAndUserId(channel.getCourseId(), userId)
                .map(m -> m.getRole() == ParticipantRole.PROFESSOR)
                .orElse(false);
    }
}

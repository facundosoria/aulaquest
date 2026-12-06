package com.utn.socialnotifications.chat.service;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.conversation.ConversationOffer;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.conversation.DenyReason;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.OpenOutcome;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.Person;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ArchiveFlags;
import com.utn.socialnotifications.chat.dto.ConversationMemberResponse;
import com.utn.socialnotifications.chat.dto.ConversationPage;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChannelLastMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.admin.AdminChatAuditService;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.directory.DirectoryLookup;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.chat.teacher.TeacherStudentRelationshipService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens, lists and closes conversations, persisting what {@link ConversationPolicy} decides.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class ConversationService {

    /** Longest motive of contact a support channel accepts. */
    private static final int SUPPORT_REASON_LENGTH = 100;

    /** Body field with the motive of a support room. */
    private static final String REASON_FIELD = "reason";

    /** Conversation rules. */
    private final ConversationPolicy policy;

    /** Channels. */
    private final ChatChannelRepository channelRepository;

    /** Channel memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Per-user mute preferences, to mark the silenced rooms in the list. */
    private final ChatChannelMuteRepository muteRepository;

    /** Historical teacher-student link, from the local course projection. */
    private final TeacherStudentRelationshipService teacherRelationship;

    /** Audit trail of the administrative support messaging. */
    private final AdminChatAuditService audit;

    /** Users directory, to validate the recipient of a support channel. */
    private final UserDirectoryService userDirectory;

    /** Messages, to tell when each room last had one. */
    private final ChatMessageRepository messageRepository;

    /**
     * Creates the service.
     *
     * @param conversationPolicy conversation rules.
     * @param channels channel repository.
     * @param members membership repository.
     * @param mutes mute preference repository.
     * @param teacherStudents historical teacher-student link.
     * @param auditService audit trail of the administrative support messaging.
     * @param directoryService Users directory, to validate a support recipient.
     * @param messages message repository, for the time of each room's newest message.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ConversationService(final ConversationPolicy conversationPolicy,
                               final ChatChannelRepository channels,
                               final ChatChannelMemberRepository members,
                               final ChatChannelMuteRepository mutes,
                               final TeacherStudentRelationshipService teacherStudents,
                               final AdminChatAuditService auditService,
                               final UserDirectoryService directoryService,
                               final ChatMessageRepository messages) {
        this.policy = conversationPolicy;
        this.channelRepository = channels;
        this.memberRepository = members;
        this.muteRepository = mutes;
        this.teacherRelationship = teacherStudents;
        this.audit = auditService;
        this.userDirectory = directoryService;
        this.messageRepository = messages;
    }

    /**
     * Opens the conversation between two people, or returns the one they already have.
     *
     * @param actor person asking.
     * @param peer person on the other side.
     * @param course course they share, when the kind needs one.
     * @param organizationId organization that owns the conversation.
     * @return the conversation.
     */
    @Transactional
    public ConversationResponse open(final Person actor, final Person peer, final CourseSnapshot course,
                                     final UUID organizationId) {
        return open(actor, peer, course, null, organizationId);
    }

    /**
     * Opens the conversation between two people, or returns the one they already have.
     *
     * <p>The reason is the motive of contact of a support room an ADMIN opens (HU3/5, T02): it is
     * required and capped for that kind, and ignored for every other.</p>
     *
     * @param actor person asking.
     * @param peer person on the other side.
     * @param course course they share, when the kind needs one.
     * @param reason motive of contact, only for an ADMIN support room.
     * @param organizationId organization that owns the conversation; the support recipient is looked up
     *                       only inside it.
     * @return the conversation.
     */
    @Transactional
    public ConversationResponse open(final Person actor, final Person peer, final CourseSnapshot course,
                                     final String reason, final UUID organizationId) {
        if (isTeacherStudentPair(actor, peer)) {
            return openTeacherStudent(actor, peer, organizationId);
        }
        final OpenOutcome outcome = policy.openDirect(actor, peer, course);
        if (outcome.kind() == null) {
            throw new ConversationDeniedException(outcome.reason());
        }
        final String pairKey = ConversationKeys.direct(outcome.kind(),
                courseIdOf(outcome.kind(), course), actor.id(), peer.id());
        return channelRepository.findByPairKey(pairKey)
                .map(channel -> requireOwner(channel, organizationId))
                .map(channel -> visible(channel, actor.id()))
                .orElseGet(() -> createDirect(outcome, pairKey,
                        new DirectOpening(actor, peer, reason, organizationId)));
    }

    /**
     * Opens an administrator support room after checking the support-management permission.
     *
     * @param actor admin asking.
     * @param peer person on the other side.
     * @param reason motive of contact.
     * @param organizationId caller's organization.
     * @return the support conversation.
     */
    @Transactional
    @RequirePermission(value = "notifications.support.manage", legacyRoles = {"ADMIN"})
    public ConversationResponse openSupport(final Person actor, final Person peer, final String reason,
                                            final UUID organizationId) {
        if (actor.role() != ParticipantRole.ADMIN) {
            throw new ConversationDeniedException(DenyReason.NOT_ALLOWED);
        }
        final OpenOutcome outcome = policy.openDirect(actor, peer, null);
        if (!outcome.isAllowed() || outcome.kind() != RoomKind.ADMIN_DIRECT) {
            throw new ConversationDeniedException(outcome.reason());
        }
        final String pairKey = ConversationKeys.direct(outcome.kind(), null, actor.id(), peer.id());
        return channelRepository.findByPairKey(pairKey)
                .map(channel -> visible(channel, actor.id()))
                .orElseGet(() -> createDirect(outcome, pairKey,
                        new DirectOpening(actor, peer, reason, organizationId)));
    }

    /**
     * Opens the direct room between a teacher and a student, resolving the link from the projection.
     *
     * <p>The course that legitimizes the contact comes from the local projection, not from the caller,
     * so nobody can invent a link. Without a shared course, or when a student tries to start a room of
     * a course that already ended, the answer is 403 (HU3/4, T03, CA3 and CA4).</p>
     *
     * @param actor one side.
     * @param peer the other side.
     * @param organizationId organization that owns the conversation.
     * @return the conversation.
     */
    private ConversationResponse openTeacherStudent(final Person actor, final Person peer,
                                                    final UUID organizationId) {
        final Person teacher = actor.role() == ParticipantRole.PROFESSOR ? actor : peer;
        final Person student = actor.role() == ParticipantRole.STUDENT ? actor : peer;
        final CourseSnapshot course = teacherRelationship.snapshotFor(teacher.id(), student.id())
                .orElseThrow(ChannelAccessDeniedException::new);
        final OpenOutcome outcome = policy.openDirect(actor, peer, course);
        if (!outcome.isAllowed()) {
            throw new ChannelAccessDeniedException();
        }
        final String pairKey = ConversationKeys.direct(outcome.kind(), course.id(), actor.id(), peer.id());
        return channelRepository.findByPairKey(pairKey)
                .map(channel -> requireOwner(channel, organizationId))
                .map(channel -> visible(channel, actor.id()))
                .orElseGet(() -> createDirect(outcome, pairKey, new DirectOpening(actor, peer, null, organizationId)));
    }

    /**
     * Returns whether the pair is one teacher and one student.
     *
     * @param actor one side.
     * @param peer the other side.
     * @return true for a teacher-student pair.
     */
    private boolean isTeacherStudentPair(final Person actor, final Person peer) {
        return (actor.role() == ParticipantRole.PROFESSOR && peer.role() == ParticipantRole.STUDENT)
                || (actor.role() == ParticipantRole.STUDENT && peer.role() == ParticipantRole.PROFESSOR);
    }


    /**
     * Makes sure the group channel of a course matches its projected state, and syncs its roster.
     *
     * <p>A draft channel stays hidden from students until the course is active; every other state is
     * the one the policy derives from the phase. It is the single entry point the projection hook
     * uses, so provisioning and roster sync run together (HU3/1, T01 and T03).</p>
     *
     * @param course course snapshot with its phase and roster.
     * @param draft true while the course is still a draft.
     * @param organizationId organization that owns the course, from its projection.
     * @return the group conversation.
     */
    @Transactional
    public ConversationResponse provisionCourseGroup(final CourseSnapshot course, final boolean draft,
                                                     final UUID organizationId) {
        final DirectPlan plan = policy.group(course);
        final String pairKey = ConversationKeys.group(course.id());
        final ChatChannel channel = channelRepository.findByPairKey(pairKey)
                .map(existing -> requireOwner(existing, organizationId))
                .orElseGet(() -> channelRepository.save(newChannel(plan, pairKey, organizationId)));
        if (draft) {
            channel.markDraft();
        } else {
            channel.applyAccess(plan.access(), Instant.now());
        }
        channelRepository.save(channel);
        syncMembers(channel.getId(), rosterOf(course));
        return toResponse(channel, null);
    }

    /**
     * Lists the conversations a person can see.
     *
     * @param userId person asking.
     * @return their conversations, without the ones that left the directory.
     */
    @Transactional(readOnly = true)
    public List<ConversationResponse> list(final UUID userId) {
        // Read once for the whole list. Asking per channel would turn the chat list, which renders
        // on every visit, into one query per room (HU3/17, T04).
        final Set<UUID> mutedChannelIds = mutedChannelsOf(userId);
        final List<ChatChannel> channels = channelRepository.findAllForMember(userId);
        final Map<UUID, List<ConversationMemberResponse>> rosters = rostersOf(channels);
        final Map<UUID, Instant> lastMessages = lastMessagesOf(channels);
        final List<ConversationResponse> visible = new ArrayList<>();
        for (final ChatChannel channel : channels) {
            final List<ConversationMemberResponse> roster = rosters.get(channel.getId());
            if (isVisibleTo(channel, userId, roster)) {
                visible.add(describe(channel, userId, mutedChannelIds.contains(channel.getId()), roster,
                        lastMessages.get(channel.getId())));
            }
        }
        return visible;
    }

    /**
     * Lists one page of conversations the user can still see.
     *
     * @param userId person asking.
     * @param page zero-based page index.
     * @param size page size.
     * @return one page of their conversations.
     */
    @Transactional(readOnly = true)
    public ConversationPage list(final UUID userId, final int page, final int size) {
        final int safePage = Math.max(0, page);
        final int safeSize = Math.max(1, size);
        final Pageable pageable = PageRequest.of(safePage, safeSize);
        final Page<ChatChannel> result = channelRepository.findVisibleForMember(userId, pageable);
        final Set<UUID> mutedChannelIds = mutedChannelsOf(userId);
        final Map<UUID, List<ConversationMemberResponse>> rosters = rostersOf(result.getContent());
        final Map<UUID, Instant> lastMessages = lastMessagesOf(result.getContent());
        final List<ConversationResponse> visible = new ArrayList<>();
        for (final ChatChannel channel : result.getContent()) {
            visible.add(describe(channel, userId, mutedChannelIds.contains(channel.getId()),
                    rosters.get(channel.getId()), lastMessages.get(channel.getId())));
        }
        return new ConversationPage(
                visible,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    /**
     * Reads the channels one person silenced.
     *
     * @param userId person asking, or null when the row describes no particular reader.
     * @return their muted channel identifiers, empty when there is no reader.
     */
    private Set<UUID> mutedChannelsOf(final UUID userId) {
        if (userId == null) {
            return Set.of();
        }
        return Set.copyOf(muteRepository.findMutedChannelIds(userId));
    }

    /**
     * Lists who belongs to a channel, requiring the caller to be a member.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @return member identifiers.
     */
    @Transactional(readOnly = true)
    public List<UUID> members(final UUID channelId, final UUID userId) {
        requireChannel(channelId);
        requireMember(channelId, userId);
        return memberIds(channelId);
    }

    /**
     * Reports a channel's state for one person.
     *
     * @param channelId channel identifier.
     * @param userId person asking.
     * @return the conversation as that person sees it.
     */
    @Transactional(readOnly = true)
    public ConversationResponse access(final UUID channelId, final UUID userId) {
        return toResponse(requireChannel(channelId), userId);
    }

    /**
     * Reports a channel's state for one person, requiring that person to be a member.
     *
     * <p>It is the HTTP read: an outsider, including an ADMIN who is not a participant, is refused
     * with 403 instead of being told who is in the room (HU3/5, T07).</p>
     *
     * @param channelId channel identifier.
     * @param userId person asking.
     * @return the conversation as that person sees it.
     */
    @Transactional(readOnly = true)
    public ConversationResponse memberAccess(final UUID channelId, final UUID userId) {
        final ChatChannel channel = requireChannel(channelId);
        requireMember(channelId, userId);
        return toResponse(channel, userId);
    }

    /**
     * Requires the caller to be an active member of the channel.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     */
    private void requireMember(final UUID channelId, final UUID userId) {
        if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
    }

    /**
     * Lists the conversations a person could start.
     *
     * @param actor person asking.
     * @param people candidates.
     * @param courses courses in play.
     * @return offers the policy allows.
     */
    public List<ConversationOffer> directory(final Person actor, final List<Person> people,
                                             final List<CourseSnapshot> courses) {
        return policy.offers(actor, people, courses);
    }

    private ConversationResponse visible(final ChatChannel channel, final UUID userId) {
        if (channel.toRoomAccess() == RoomAccess.HIDDEN) {
            throw new ConversationDeniedException(DenyReason.COURSE_ARCHIVED);
        }
        return toResponse(channel, userId);
    }

    private ConversationResponse createDirect(final OpenOutcome outcome, final String pairKey,
                                              final DirectOpening opening) {
        final Person actor = opening.actor();
        final Person peer = opening.peer();
        final String reason = opening.reason();
        if (!outcome.isAllowed()) {
            throw new ConversationDeniedException(outcome.reason());
        }
        final boolean support = outcome.kind() == RoomKind.ADMIN_DIRECT;
        // Validate the motive before creating anything, so an invalid one does not leave a channel.
        final String supportReason = support ? supportReason(reason) : null;
        if (support) {
            requireUsableRecipient(peer.id(), opening.organizationId());
        }
        final ChatChannel channel = saveNew(outcome.plan(), pairKey, opening.organizationId());
        if (support) {
            channel.assignReason(supportReason);
            channelRepository.save(channel);
            audit.record(actor.id(), peer.id(), channel.getId(), channel.getReason());
        }
        final Instant joinedAt = Instant.now();
        saveMember(channel.getId(), actor.id(), actor.role(), joinedAt);
        saveMember(channel.getId(), peer.id(), peer.role(), joinedAt);
        return toResponse(channel, actor.id());
    }

    /**
     * Validates and normalizes the motive of contact of a support room.
     *
     * @param reason raw motive.
     * @return the trimmed motive.
     * @throws InvalidChatRequestException when it is missing or longer than the cap.
     */
    private String supportReason(final String reason) {
        if (reason == null || reason.isBlank()) {
            throw InvalidChatRequestException.required(REASON_FIELD);
        }
        if (reason.trim().length() > SUPPORT_REASON_LENGTH) {
            throw new InvalidChatRequestException(REASON_FIELD, NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", SUPPORT_REASON_LENGTH), "The reason is longer than allowed.");
        }
        return reason.trim();
    }

    /**
     * Requires the recipient of a support channel to be an existing, active account (HU3/5).
     *
     * @param recipientId the contacted user.
     * @param organizationId organization the user must belong to.
     * @throws com.utn.socialnotifications.chat.directory.UserNotFoundException when the account does not exist.
     * @throws ChannelAccessDeniedException when the account exists but is not active.
     */
    private void requireUsableRecipient(final UUID recipientId, final UUID organizationId) {
        final DirectoryLookup recipient = userDirectory.lookup(recipientId, organizationId);
        if (!recipient.active()) {
            throw new ChannelAccessDeniedException();
        }
    }

    private ChatChannel saveNew(final DirectPlan plan, final String pairKey, final UUID organizationId) {
        try {
            return channelRepository.saveAndFlush(newChannel(plan, pairKey, organizationId));
        } catch (DataIntegrityViolationException ex) {
            // Two requests opened the same pair at once; the unique pair key decided which one won.
            return channelRepository.findByPairKey(pairKey)
                    .orElseThrow(ConversationNotFoundException::new);
        }
    }

    private ChatChannel newChannel(final DirectPlan plan, final String pairKey, final UUID organizationId) {
        return ChatChannel.fromPlan(UUID.randomUUID(), plan.kind().name(), plan, pairKey, Instant.now(),
                Objects.requireNonNull(organizationId, "organizationId"));
    }

    /**
     * Answers 404 when a channel found by its key belongs to another organization, so one tenant
     * can never read or reshape the channel of another.
     *
     * @param channel channel found by its pair key.
     * @param organizationId organization of the caller.
     * @return the same channel.
     */
    private ChatChannel requireOwner(final ChatChannel channel, final UUID organizationId) {
        if (!channel.getOrganizationId().equals(organizationId)) {
            throw new ConversationNotFoundException();
        }
        return channel;
    }

    /**
     * Who opens a direct room, with whom, why and for which organization.
     *
     * @param actor person asking.
     * @param peer person on the other side.
     * @param reason motive of contact, only for an ADMIN support room.
     * @param organizationId organization that owns the room.
     */
    private record DirectOpening(Person actor, Person peer, String reason, UUID organizationId) {
    }

    private UUID courseIdOf(final RoomKind kind, final CourseSnapshot course) {
        if (course == null || kind == RoomKind.STAFF || kind == RoomKind.ADMIN_DIRECT) {
            return null;
        }
        return course.id();
    }

    private ChatChannel requireChannel(final UUID channelId) {
        return channelRepository.findById(channelId).orElseThrow(ConversationNotFoundException::new);
    }

    /**
     * Brings the channel's membership in line with the roster.
     *
     * <p>Somebody who is no longer on the roster has their membership closed, not deleted: the row
     * keeps when they joined and when they left, which is what the schema's partial unique index is
     * for. People who are still on it keep the membership they already had, so a roster sync does
     * not reset everybody's join date.</p>
     *
     * @param channelId channel identifier.
     * @param roster who should belong, and with which role.
     */
    private void syncMembers(final UUID channelId, final Map<UUID, ParticipantRole> roster) {
        final Instant now = Instant.now();
        for (final ChatChannelMember member : memberRepository.findByChannelIdAndLeftAtIsNull(channelId)) {
            if (!roster.containsKey(member.getUserId())) {
                member.markLeft(now);
                memberRepository.save(member);
            }
        }
        for (final Map.Entry<UUID, ParticipantRole> entry : roster.entrySet()) {
            if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, entry.getKey())) {
                saveMember(channelId, entry.getKey(), entry.getValue(), now);
            }
        }
    }

    /**
     * Tells whether the group channel of a course already has exactly the people of its roster as active
     * members. It reads only: it asks what {@link #provisionCourseGroup} would have to write.
     *
     * @param course course snapshot with its roster.
     * @return false when the channel does not exist or its active members differ from the roster.
     */
    @Transactional(readOnly = true)
    public boolean courseGroupMatchesRoster(final CourseSnapshot course) {
        final Optional<ChatChannel> channel = channelRepository.findByPairKey(ConversationKeys.group(course.id()));
        if (channel.isEmpty()) {
            return false;
        }
        final Set<UUID> active = new HashSet<>();
        for (final ChatChannelMember member : memberRepository.findByChannelIdAndLeftAtIsNull(channel.get().getId())) {
            active.add(member.getUserId());
        }
        return active.equals(rosterOf(course).keySet());
    }

    private Map<UUID, ParticipantRole> rosterOf(final CourseSnapshot course) {
        final Map<UUID, ParticipantRole> roster = new LinkedHashMap<>();
        for (final UUID studentId : course.studentIds()) {
            roster.put(studentId, ParticipantRole.STUDENT);
        }
        // Teachers after students on purpose: somebody who is both in a course is there to teach it.
        for (final UUID teacherId : course.teacherIds()) {
            roster.put(teacherId, ParticipantRole.PROFESSOR);
        }
        return roster;
    }

    private void saveMember(final UUID channelId, final UUID userId, final ParticipantRole role,
                            final Instant joinedAt) {
        memberRepository.save(new ChatChannelMember(UUID.randomUUID(), channelId, userId, role, joinedAt));
    }

    private List<UUID> memberIds(final UUID channelId) {
        final List<UUID> ids = new ArrayList<>();
        for (final ChatChannelMember member : memberRepository.findByChannelIdAndLeftAtIsNull(channelId)) {
            ids.add(member.getUserId());
        }
        return ids;
    }

    /**
     * Whether a channel is listed to this person.
     *
     * <p>A draft course channel is listed only to its teachers: it is the room they configure before
     * the course starts, and the student must not see it yet (HU3/1, CA4). Any other channel follows
     * the access the policy gave it.</p>
     *
     * @param channel channel.
     * @param userId person asking.
     * @param roster active members of the channel, already loaded.
     * @return true when it should be listed.
     */
    private boolean isVisibleTo(final ChatChannel channel, final UUID userId,
                                final List<ConversationMemberResponse> roster) {
        if (channel.getStatus() == ChannelStatus.DRAFT) {
            return roster.stream()
                    .anyMatch(row -> row.userId().equals(userId) && row.role() == ParticipantRole.PROFESSOR);
        }
        return channel.toRoomAccess() != RoomAccess.HIDDEN;
    }

    /**
     * Describes one channel for one reader, resolving their mute preference for it.
     *
     * <p>For a whole list, use {@code describe} with the preferences and rosters read once: this one
     * costs queries per call. A null reader has no preference to resolve, so the room is reported as
     * audible.</p>
     *
     * @param channel channel to describe.
     * @param userId reader, or null when the row describes no particular one.
     * @return the conversation row.
     */
    private ConversationResponse toResponse(final ChatChannel channel, final UUID userId) {
        final boolean muted = userId != null
                && muteRepository.findByChannelIdAndUserId(channel.getId(), userId)
                        .map(ChatChannelMute::isMuted)
                        .orElse(false);
        return describe(channel, userId, muted, membersOf(channel.getId()),
                lastMessagesOf(List.of(channel)).get(channel.getId()));
    }

    /**
     * Builds the row of one channel from data the caller already read.
     *
     * <p>Whether the reader belongs to the room comes from its roster, so describing a channel never
     * asks the database again.</p>
     *
     * @param channel channel to describe.
     * @param userId reader, or null when the row describes no particular one.
     * @param muted whether the reader silenced the channel.
     * @param roster active members of the channel.
     * @param lastMessageAt when its newest visible message was written, or null when it has none.
     * @return the conversation row.
     */
    private ConversationResponse describe(final ChatChannel channel, final UUID userId, final boolean muted,
                                          final List<ConversationMemberResponse> roster,
                                          final Instant lastMessageAt) {
        final List<UUID> memberIds = new ArrayList<>();
        for (final ConversationMemberResponse row : roster) {
            memberIds.add(row.userId());
        }
        final boolean member = userId == null || memberIds.contains(userId);
        final RoomAccess access = channel.toRoomAccess();
        final boolean canWrite = member && policy.canWrite(access);
        final ArchiveFlags archive = new ArchiveFlags(channel.getArchiveEffect(),
                channel.isAiInteractionsPreserved(), channel.isPendingModerationKept());
        return new ConversationResponse(channel.getId(), channel.getRoomKind(),
                channel.getCourseId(), access, canWrite, archive, memberIds, muted, roster, lastMessageAt);
    }

    /**
     * When each channel last had a message every member can read, read with one query.
     *
     * @param channels channels to describe.
     * @return time of the newest visible message, by channel identifier; a channel without one is absent.
     */
    private Map<UUID, Instant> lastMessagesOf(final List<ChatChannel> channels) {
        final Map<UUID, Instant> times = new LinkedHashMap<>();
        if (channels.isEmpty()) {
            return times;
        }
        final List<UUID> channelIds = channels.stream().map(ChatChannel::getId).toList();
        for (final ChannelLastMessage row : messageRepository.findLastMessageTimes(channelIds)) {
            times.put(row.channelId(), row.lastMessageAt());
        }
        return times;
    }

    /**
     * Active members of a channel, with the role stored on the membership.
     *
     * @param channelId channel identifier
     * @return the list of active members with their roles
     */
    private List<ConversationMemberResponse> membersOf(final UUID channelId) {
        final List<ConversationMemberResponse> members = new ArrayList<>();
        for (final ChatChannelMember member : memberRepository.findByChannelIdAndLeftAtIsNull(channelId)) {
            members.add(new ConversationMemberResponse(member.getUserId(), member.getMemberRole()));
        }
        return members;
    }

    /**
     * Active members of several channels, read with one query.
     *
     * <p>Asking per channel would turn the chat list into one query per room. Every channel gets an
     * entry, empty when nobody belongs to it.</p>
     *
     * @param channels channels to describe.
     * @return roster of each channel, by channel identifier.
     */
    private Map<UUID, List<ConversationMemberResponse>> rostersOf(final List<ChatChannel> channels) {
        if (channels.isEmpty()) {
            return new LinkedHashMap<>();
        }
        final List<UUID> channelIds = channels.stream().map(ChatChannel::getId).toList();
        final Map<UUID, List<ConversationMemberResponse>> rosters = memberRepository
                .findByChannelIdInAndLeftAtIsNull(channelIds).stream()
                .collect(Collectors.groupingBy(ChatChannelMember::getChannelId, LinkedHashMap::new,
                        Collectors.mapping(ConversationService::rowOf, Collectors.toList())));
        for (final UUID channelId : channelIds) {
            rosters.putIfAbsent(channelId, List.of());
        }
        return rosters;
    }

    private static ConversationMemberResponse rowOf(final ChatChannelMember member) {
        return new ConversationMemberResponse(member.getUserId(), member.getMemberRole());
    }
}

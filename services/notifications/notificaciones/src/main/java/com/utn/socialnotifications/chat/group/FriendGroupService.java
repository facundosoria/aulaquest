package com.utn.socialnotifications.chat.group;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Social groups of friends: rooms bound to no course, created by the members themselves.
 *
 * <p>Nobody is put in a group without asking (HU-06 T03): the creator joins it, and every other
 * person gets an invitation that rings the bell and waits in their pending invitations until they
 * accept or decline it. Any member can invite more people.</p>
 *
 * <p>A directed block is checked when people are invited and again when an invitation is accepted.
 * After someone joined, later blocks do not mute or evict anyone here: send-time enforcement stays on
 * {@code DIRECT} and message requests.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
public class FriendGroupService {

    /** Fewest people a group may hold, including the creator and the people invited. */
    public static final int MIN_MEMBERS = 2;

    /** Most people a group may hold, counting the invitations still pending. */
    public static final int MAX_MEMBERS = 50;

    /** Fallback title when the caller sends none. */
    static final String DEFAULT_TITLE = "Grupo";

    /** Title column length. */
    private static final int TITLE_LENGTH = 120;

    /** JSON / problem field for the member list. */
    private static final String MEMBER_IDS = "member_ids";

    /** Rooms. */
    private final ChatChannelRepository channels;

    /** Memberships. */
    private final ChatChannelMemberRepository members;

    /** Invitations to the groups. */
    private final GroupInvitationRepository invitations;

    /** Conversation listing and access. */
    private final ConversationService conversations;

    /** Conversation plans. */
    private final ConversationPolicy policy;

    /** Who can be invited. */
    private final RequestAudience audience;

    /** Directed peer blocks. */
    private final ChatUserBlockRepository blocks;

    /** Bell, rung for each invitation. */
    private final ChatBellNotifier bell;

    /** Clock. */
    private final Clock clock;

    /** Organization of the caller, validated by the gateway. */
    private final OrganizationContext organizations;

    /**
     * Creates the service.
     *
     * @param channelRepository rooms.
     * @param memberRepository memberships.
     * @param invitationRepository invitations to the groups.
     * @param conversationService conversation listing and access.
     * @param conversationPolicy conversation plans.
     * @param requestAudience who can be invited.
     * @param blockRepository directed peer blocks.
     * @param bellNotifier bell.
     * @param serviceClock clock.
     * @param organizationContext organization of the caller.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public FriendGroupService(final ChatChannelRepository channelRepository,
                              final ChatChannelMemberRepository memberRepository,
                              final GroupInvitationRepository invitationRepository,
                              final ConversationService conversationService,
                              final ConversationPolicy conversationPolicy,
                              final RequestAudience requestAudience,
                              final ChatUserBlockRepository blockRepository,
                              final ChatBellNotifier bellNotifier,
                              final Clock serviceClock,
                              final OrganizationContext organizationContext) {
        this.channels = channelRepository;
        this.members = memberRepository;
        this.invitations = invitationRepository;
        this.conversations = conversationService;
        this.policy = conversationPolicy;
        this.audience = requestAudience;
        this.blocks = blockRepository;
        this.bell = bellNotifier;
        this.clock = serviceClock;
        this.organizations = organizationContext;
    }

    /**
     * Creates a group with the caller as its only member and invites the named people.
     *
     * @param creatorId caller.
     * @param request title and people to invite.
     * @return the new room, with the caller alone until somebody accepts.
     */
    @Transactional
    public ConversationResponse create(final UUID creatorId, final CreateFriendGroupRequest request) {
        if (request == null) {
            throw InvalidChatRequestException.required("request");
        }
        Set<UUID> memberIds = collectMembers(creatorId, request.memberIds());
        rejectBlockedPairs(memberIds);
        for (UUID memberId : memberIds) {
            if (!memberId.equals(creatorId)) {
                audience.requireListed(memberId);
            }
        }
        ChatChannel channel = channels.saveAndFlush(ChatChannel.fromPlan(
                UUID.randomUUID(),
                titleOf(request.title()),
                policy.friendGroup(),
                null,
                clock.instant(),
                organizations.currentOrganizationId()));
        join(channel.getId(), creatorId);
        for (UUID memberId : memberIds) {
            if (!memberId.equals(creatorId)) {
                invite(channel, creatorId, memberId);
            }
        }
        return conversations.memberAccess(channel.getId(), creatorId);
    }

    /**
     * Invites people to a group the caller already belongs to. Members and people already invited
     * are skipped.
     *
     * @param actorId caller.
     * @param channelId group.
     * @param request people to invite.
     * @return the room.
     */
    @Transactional
    public ConversationResponse addMembers(final UUID actorId, final UUID channelId,
                                           final AddFriendGroupMembersRequest request) {
        ChatChannel channel = requireFriendGroup(channelId, actorId);
        if (request == null || request.memberIds() == null || request.memberIds().isEmpty()) {
            throw InvalidChatRequestException.required(MEMBER_IDS);
        }
        Set<UUID> current = currentMemberIds(channelId);
        Set<UUID> incoming = new LinkedHashSet<>();
        for (UUID memberId : request.memberIds()) {
            if (memberId != null && !current.contains(memberId) && !hasPendingInvitation(channelId, memberId)) {
                incoming.add(memberId);
            }
        }
        long pending = invitations.countByChannelIdAndStatus(channelId, GroupInvitationStatus.PENDING);
        if (current.size() + pending + incoming.size() > MAX_MEMBERS) {
            throw tooMany();
        }
        Set<UUID> together = new LinkedHashSet<>(current);
        together.addAll(incoming);
        rejectBlockedPairs(together);
        for (UUID memberId : incoming) {
            audience.requireListed(memberId);
            invite(channel, actorId, memberId);
        }
        return conversations.memberAccess(channelId, actorId);
    }

    /**
     * Lists the invitations waiting for the caller, newest first.
     *
     * @param inviteeId caller.
     * @return the pending invitations.
     */
    @Transactional(readOnly = true)
    public List<GroupInvitationResponse> pendingInvitations(final UUID inviteeId) {
        final List<GroupInvitation> pending =
                invitations.findByInviteeIdAndStatusOrderByInvitedAtDesc(inviteeId, GroupInvitationStatus.PENDING);
        if (pending.isEmpty()) {
            return List.of();
        }
        // One query for every group named in the list, not one per invitation.
        final Map<UUID, String> titles = new HashMap<>();
        for (final ChatChannel group : channels.findAllById(
                pending.stream().map(GroupInvitation::getChannelId).distinct().toList())) {
            titles.put(group.getId(), group.getName());
        }
        return pending.stream()
                .map(invitation -> new GroupInvitationResponse(
                        invitation.getId(),
                        invitation.getChannelId(),
                        titles.getOrDefault(invitation.getChannelId(), DEFAULT_TITLE),
                        invitation.getInviterId(),
                        audience.nameOf(invitation.getInviterId()),
                        invitation.getInvitedAt()))
                .toList();
    }

    /**
     * The caller accepts an invitation and joins the group.
     *
     * @param inviteeId caller.
     * @param invitationId invitation.
     * @return the room the caller joined.
     * @throws GroupInvitationNotFoundException when no such invitation is addressed to the caller.
     * @throws GroupInvitationDecidedException when it was already answered.
     * @throws SendDeniedException when the caller and a member block each other.
     */
    @Transactional
    public ConversationResponse accept(final UUID inviteeId, final UUID invitationId) {
        GroupInvitation invitation = pendingAddressedTo(inviteeId, invitationId);
        UUID channelId = invitation.getChannelId();
        Set<UUID> current = currentMemberIds(channelId);
        if (!current.contains(inviteeId)) {
            if (current.size() >= MAX_MEMBERS) {
                throw tooMany();
            }
            Set<UUID> together = new LinkedHashSet<>(current);
            together.add(inviteeId);
            rejectBlockedPairs(together);
            join(channelId, inviteeId);
        }
        invitation.accept(clock.instant());
        invitations.save(invitation);
        return conversations.memberAccess(channelId, inviteeId);
    }

    /**
     * The caller declines an invitation. Nobody is told; the caller can be invited again later.
     *
     * @param inviteeId caller.
     * @param invitationId invitation.
     * @throws GroupInvitationNotFoundException when no such invitation is addressed to the caller.
     * @throws GroupInvitationDecidedException when it was already answered.
     */
    @Transactional
    public void decline(final UUID inviteeId, final UUID invitationId) {
        GroupInvitation invitation = pendingAddressedTo(inviteeId, invitationId);
        invitation.decline(clock.instant());
        invitations.save(invitation);
    }

    /**
     * Removes the caller from a group.
     *
     * @param actorId caller.
     * @param channelId group.
     */
    @Transactional
    public void leave(final UUID actorId, final UUID channelId) {
        requireFriendGroup(channelId, actorId);
        members.findByChannelIdAndUserIdAndLeftAtIsNull(channelId, actorId)
                .ifPresent(member -> {
                    member.markLeft(clock.instant());
                    members.save(member);
                });
    }

    private void join(final UUID channelId, final UUID userId) {
        members.save(new ChatChannelMember(
                UUID.randomUUID(), channelId, userId, audience.roleOf(userId), clock.instant()));
    }

    private void invite(final ChatChannel channel, final UUID inviterId, final UUID inviteeId) {
        invitations.save(new GroupInvitation(UUID.randomUUID(), channel.getId(), inviterId, inviteeId,
                clock.instant()));
        ringAfterCommit(channel.getOrganizationId(), inviteeId, audience.nameOf(inviterId),
                channel.getName());
    }

    /**
     * Rings the person invited once the invitation is committed, so one that rolls back never rings.
     *
     * @param organizationId organization the bell row belongs to.
     * @param inviteeId person invited.
     * @param inviterName inviter's name, or null.
     * @param groupTitle name of the group.
     */
    private void ringAfterCommit(final UUID organizationId, final UUID inviteeId, final String inviterName,
                                 final String groupTitle) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            bell.notifyGroupInvitation(organizationId, inviteeId, inviterName, groupTitle);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                bell.notifyGroupInvitation(organizationId, inviteeId, inviterName, groupTitle);
            }
        });
    }

    private boolean hasPendingInvitation(final UUID channelId, final UUID inviteeId) {
        return invitations.existsByChannelIdAndInviteeIdAndStatus(channelId, inviteeId,
                GroupInvitationStatus.PENDING);
    }

    private GroupInvitation pendingAddressedTo(final UUID inviteeId, final UUID invitationId) {
        GroupInvitation invitation = invitations.findById(invitationId)
                .filter(found -> found.getInviteeId().equals(inviteeId))
                .orElseThrow(GroupInvitationNotFoundException::new);
        if (!invitation.isPending()) {
            throw new GroupInvitationDecidedException();
        }
        return invitation;
    }

    private ChatChannel requireFriendGroup(final UUID channelId, final UUID actorId) {
        ChatChannel channel = channels.findById(channelId).orElseThrow(ChannelAccessDeniedException::new);
        if (channel.getRoomKind() != RoomKind.FRIEND_GROUP) {
            throw new ChannelAccessDeniedException();
        }
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, actorId)) {
            throw new ChannelAccessDeniedException();
        }
        return channel;
    }

    private Set<UUID> collectMembers(final UUID creatorId, final List<UUID> requested) {
        if (requested == null || requested.isEmpty()) {
            throw InvalidChatRequestException.required(MEMBER_IDS);
        }
        Set<UUID> memberIds = new LinkedHashSet<>();
        memberIds.add(creatorId);
        for (UUID memberId : requested) {
            if (memberId != null) {
                memberIds.add(memberId);
            }
        }
        if (memberIds.size() < MIN_MEMBERS) {
            throw InvalidChatRequestException.required(MEMBER_IDS);
        }
        if (memberIds.size() > MAX_MEMBERS) {
            throw tooMany();
        }
        return memberIds;
    }

    private void rejectBlockedPairs(final Set<UUID> memberIds) {
        List<UUID> ids = List.copyOf(memberIds);
        for (int i = 0; i < ids.size(); i++) {
            for (int j = i + 1; j < ids.size(); j++) {
                UUID one = ids.get(i);
                UUID other = ids.get(j);
                if (blocks.existsByBlockerIdAndBlockedIdAndActiveTrue(one, other)
                        || blocks.existsByBlockerIdAndBlockedIdAndActiveTrue(other, one)) {
                    throw new SendDeniedException(DenialReason.PEER_BLOCKED);
                }
            }
        }
    }

    private Set<UUID> currentMemberIds(final UUID channelId) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (ChatChannelMember member : members.findByChannelIdAndLeftAtIsNull(channelId)) {
            ids.add(member.getUserId());
        }
        return ids;
    }

    private static InvalidChatRequestException tooMany() {
        return new InvalidChatRequestException(MEMBER_IDS, NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                Map.of("max", MAX_MEMBERS), "Too many members in the group.");
    }

    private static String titleOf(final String title) {
        if (title == null || title.isBlank()) {
            return DEFAULT_TITLE;
        }
        String trimmed = title.trim();
        if (trimmed.length() > TITLE_LENGTH) {
            throw new InvalidChatRequestException("title", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", TITLE_LENGTH), "Title exceeds maximum length.");
        }
        return trimmed;
    }
}

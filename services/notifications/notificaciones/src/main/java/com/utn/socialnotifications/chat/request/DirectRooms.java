package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * The DIRECT rooms: one per pair of people, bound to no course, found by its pair key.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class DirectRooms {

    /** Rooms. */
    private final ChatChannelRepository channels;

    /** Room memberships. */
    private final ChatChannelMemberRepository members;

    /** Conversation rules, for the plan of a DIRECT room. */
    private final ConversationPolicy policy;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the rooms.
     *
     * @param channelRepository rooms.
     * @param memberRepository room memberships.
     * @param conversationPolicy conversation rules.
     * @param serviceClock clock.
     */
    public DirectRooms(final ChatChannelRepository channelRepository, final ChatChannelMemberRepository memberRepository,
                       final ConversationPolicy conversationPolicy, final Clock serviceClock) {
        this.channels = channelRepository;
        this.members = memberRepository;
        this.policy = conversationPolicy;
        this.clock = serviceClock;
    }

    /**
     * Finds the room of two people.
     *
     * @param oneId one person.
     * @param otherId the other, in any order.
     * @return their room, if they have one.
     */
    public Optional<ChatChannel> find(final UUID oneId, final UUID otherId) {
        return channels.findByPairKey(pairKey(oneId, otherId));
    }

    /**
     * Creates the room of two people, with nobody in it yet.
     *
     * @param oneId one person.
     * @param otherId the other.
     * @param organizationId organization that owns the room.
     * @return the room.
     * @throws RequestPendingException when both wrote to each other at the same instant and the other
     *         room won; the caller retries and finds it.
     */
    public ChatChannel create(final UUID oneId, final UUID otherId, final UUID organizationId) {
        try {
            return channels.saveAndFlush(ChatChannel.fromPlan(UUID.randomUUID(), RoomKind.DIRECT.name(),
                    policy.globalDirect(), pairKey(oneId, otherId), clock.instant(), organizationId));
        } catch (DataIntegrityViolationException ex) {
            throw new RequestPendingException(ex);
        }
    }

    /**
     * Puts somebody in a room, unless they already are.
     *
     * @param channelId room.
     * @param userId person.
     * @param role their role.
     */
    public void join(final UUID channelId, final UUID userId, final ParticipantRole role) {
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            members.save(new ChatChannelMember(UUID.randomUUID(), channelId, userId, role, clock.instant()));
        }
    }

    private static String pairKey(final UUID oneId, final UUID otherId) {
        return ConversationKeys.direct(RoomKind.DIRECT, null, oneId, otherId);
    }
}

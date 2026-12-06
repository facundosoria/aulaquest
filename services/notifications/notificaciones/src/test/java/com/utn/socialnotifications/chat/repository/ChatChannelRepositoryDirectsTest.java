package com.utn.socialnotifications.chat.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

/**
 * Proves, against a real (H2) persistence context, that the direct room lookup only returns the
 * rooms the person still belongs to.
 */
@DataJpaTest
class ChatChannelRepositoryDirectsTest {

    private static final Instant AT = Instant.parse("2026-10-27T10:00:00Z");

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ChatChannelMemberRepository members;

    private final UUID me = UUID.randomUUID();

    private String room(final UUID peer, final boolean iBelong) {
        final String key = ConversationKeys.direct(RoomKind.DIRECT, null, me, peer);
        final ChatChannel channel = channels.saveAndFlush(ChatChannel.fromPlan(UUID.randomUUID(), "DIRECT",
                new ConversationPolicy().globalDirect(), key, AT, Organizations.ORG_A));
        if (iBelong) {
            members.saveAndFlush(
                    new ChatChannelMember(UUID.randomUUID(), channel.getId(), me, ParticipantRole.STUDENT, AT));
        }
        members.saveAndFlush(
                new ChatChannelMember(UUID.randomUUID(), channel.getId(), peer, ParticipantRole.STUDENT, AT));
        return key;
    }

    @Test
    void returnsTheRoomsTheCallerBelongsToAndNoOthers() {
        final String mine = room(UUID.randomUUID(), true);
        final String notMine = room(UUID.randomUUID(), false);

        final List<ChatChannel> found = channels.findDirectsOfMember(me, List.of(mine, notMine));

        assertEquals(1, found.size());
        assertEquals(mine, found.get(0).getPairKey());
    }

    @Test
    void ignoresRoomsOutsideTheAskedKeys() {
        room(UUID.randomUUID(), true);

        assertTrue(channels.findDirectsOfMember(me, List.of("DIRECT|-|x|y")).isEmpty());
    }
}

package com.utn.socialnotifications.chat.block;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendContext;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PeerBlockRuleTest {

    private ChatUserBlockRepository blocks;
    private PeerBlockRule rule;
    private final UUID ada = UUID.randomUUID();
    private final UUID bea = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        blocks = mock(ChatUserBlockRepository.class);
        rule = new PeerBlockRule(blocks);
    }

    @Test
    void ignoresRoomsThatAreNotPeerChats() {
        Optional<DenialReason> verdict = rule.check(context(RoomKind.GROUP, ada, List.of(ada, bea)));
        assertTrue(verdict.isEmpty());
    }

    @Test
    void rejectsADirectSendWhenThereIsABlockBetweenSenderAndRecipient() {
        when(blocks.existsActiveBetween(ada, bea)).thenReturn(true);

        Optional<DenialReason> verdict = rule.check(context(RoomKind.DIRECT, ada, List.of(ada, bea)));

        assertEquals(Optional.of(DenialReason.PEER_BLOCKED), verdict);
    }

    @Test
    void letsADirectSendThroughWhenNobodyIsBlocked() {
        Optional<DenialReason> verdict = rule.check(context(RoomKind.DIRECT, ada, List.of(ada, bea)));

        assertTrue(verdict.isEmpty());
    }

    private SendContext context(final RoomKind kind, final UUID sender, final List<UUID> members) {
        ConversationResponse room = new ConversationResponse(
                UUID.randomUUID(), kind, null, RoomAccess.OPEN, true, null, members);
        return new SendContext(sender, room);
    }
}

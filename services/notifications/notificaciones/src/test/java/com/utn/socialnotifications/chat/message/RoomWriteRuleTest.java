package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RoomWriteRuleTest {

    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private final RoomWriteRule rule = new RoomWriteRule();

    @Test
    void aWritableRoomPasses() {
        assertTrue(rule.check(context(RoomAccess.OPEN, true)).isEmpty());
    }

    @Test
    void anOpenRoomWhereTheSenderIsNotAMemberIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER), rule.check(outsider(RoomAccess.OPEN)));
    }

    @Test
    void anOutsiderIsToldNothingAboutAClosedOrArchivedRoom() {
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER), rule.check(outsider(RoomAccess.CLOSED)));
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER), rule.check(outsider(RoomAccess.HIDDEN)));
    }

    @Test
    void aMemberOfAClosedRoomIsRefusedAsClosed() {
        assertEquals(Optional.of(DenialReason.ROOM_CLOSED), rule.check(context(RoomAccess.CLOSED, false)));
    }

    @Test
    void aMemberOfAnArchivedRoomIsRefusedAsArchived() {
        assertEquals(Optional.of(DenialReason.ROOM_ARCHIVED), rule.check(context(RoomAccess.HIDDEN, false)));
    }

    private static SendContext context(final RoomAccess access, final boolean canWrite) {
        ConversationResponse room = new ConversationResponse(
                UUID.randomUUID(), RoomKind.GROUP, UUID.randomUUID(), access, canWrite, null, List.of(SENDER));
        return new SendContext(SENDER, room);
    }

    private static SendContext outsider(final RoomAccess access) {
        ConversationResponse room = new ConversationResponse(
                UUID.randomUUID(), RoomKind.GROUP, UUID.randomUUID(), access, false, null, List.of(UUID.randomUUID()));
        return new SendContext(SENDER, room);
    }
}

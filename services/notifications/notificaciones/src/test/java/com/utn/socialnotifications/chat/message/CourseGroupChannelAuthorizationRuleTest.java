package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests of {@link CourseGroupChannelAuthorizationRule} (HU3/1, T05, CA2 and CA3).
 */
@DisplayName("HU3/1 / T05 — Course group authorization rule")
class CourseGroupChannelAuthorizationRuleTest {

    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private final CourseGroupChannelAuthorizationRule rule = new CourseGroupChannelAuthorizationRule();

    @Test
    @DisplayName("A member of a writable group passes")
    void aMemberOfAWritableGroupPasses() {
        assertTrue(rule.check(group(RoomAccess.OPEN, true, List.of(SENDER))).isEmpty());
    }

    @Test
    @DisplayName("An outsider of a group is refused as not a member")
    void anOutsiderIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER),
                rule.check(group(RoomAccess.OPEN, false, List.of(UUID.randomUUID()))));
    }

    @Test
    @DisplayName("A member of a read-only or draft group is refused as closed")
    void aMemberOfANonWritableGroupIsRefusedAsClosed() {
        assertEquals(Optional.of(DenialReason.ROOM_CLOSED),
                rule.check(group(RoomAccess.CLOSED, false, List.of(SENDER))));
        assertEquals(Optional.of(DenialReason.ROOM_CLOSED),
                rule.check(group(RoomAccess.HIDDEN, false, List.of(SENDER))));
    }

    @Test
    @DisplayName("A direct room is left to the other rules")
    void aDirectRoomIsLeftToTheOtherRules() {
        ConversationResponse peer = new ConversationResponse(UUID.randomUUID(), RoomKind.STUDENT_PAIR,
                UUID.randomUUID(), RoomAccess.OPEN, true, null, List.of(SENDER, UUID.randomUUID()));
        assertTrue(rule.check(new SendContext(SENDER, peer)).isEmpty());
    }

    private static SendContext group(final RoomAccess access, final boolean canWrite, final List<UUID> members) {
        ConversationResponse room = new ConversationResponse(
                UUID.randomUUID(), RoomKind.GROUP, UUID.randomUUID(), access, canWrite, null, members);
        return new SendContext(SENDER, room);
    }
}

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

class StudentPairRuleTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CAL = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final StudentPairRule rule = new StudentPairRule();

    @Test
    void aMemberOfAnActiveCourseBoundPairPasses() {
        assertTrue(rule.check(pair(ADA, COURSE, List.of(ADA, BEA))).isEmpty());
    }

    @Test
    void aSenderOutsideThePairIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER), rule.check(pair(CAL, COURSE, List.of(ADA, BEA))));
    }

    @Test
    void aPairWithoutACourseIsRefusedBecauseItHasNoSharedCourse() {
        assertEquals(Optional.of(DenialReason.NOT_ALLOWED), rule.check(pair(ADA, null, List.of(ADA, BEA))));
    }

    @Test
    void aPairThatIsNotExactlyTwoPeopleIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_ALLOWED), rule.check(pair(ADA, COURSE, List.of(ADA, BEA, CAL))));
        assertEquals(Optional.of(DenialReason.NOT_ALLOWED), rule.check(pair(ADA, COURSE, List.of(ADA))));
    }

    @Test
    void aPairOfTheSamePersonIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_ALLOWED), rule.check(pair(ADA, COURSE, List.of(ADA, ADA))));
    }

    @Test
    void otherRoomKindsAreNotThisRulesBusiness() {
        for (RoomKind kind : List.of(RoomKind.STUDENT_TEACHER, RoomKind.STAFF, RoomKind.ADMIN_DIRECT, RoomKind.GROUP)) {
            ConversationResponse room = new ConversationResponse(
                    UUID.randomUUID(), kind, null, RoomAccess.OPEN, true, null, List.of(ADA, BEA, CAL));

            assertTrue(rule.check(new SendContext(ADA, room)).isEmpty(), kind.name());
        }
    }

    private static SendContext pair(final UUID sender, final UUID courseId, final List<UUID> members) {
        ConversationResponse room = new ConversationResponse(
                UUID.randomUUID(), RoomKind.STUDENT_PAIR, courseId, RoomAccess.OPEN, true, null, members);
        return new SendContext(sender, room);
    }
}

package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests of {@link AdminSupportAuthorizationRule} (HU3/5, T03 and T05).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU3/5 / T03 — Admin support authorization rule")
class AdminSupportAuthorizationRuleTest {

    private static final UUID CHANNEL = UUID.randomUUID();
    private static final UUID ADMIN = UUID.randomUUID();
    private static final UUID RECIPIENT = UUID.randomUUID();

    @Mock
    private ChatChannelMemberRepository memberRepository;

    @InjectMocks
    private AdminSupportAuthorizationRule rule;

    @BeforeEach
    void setUp() {
        lenient().when(memberRepository.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(List.of(
                member(ADMIN, ParticipantRole.ADMIN),
                member(RECIPIENT, ParticipantRole.STUDENT)));
    }

    @Test
    @DisplayName("The rule only acts on admin-direct rooms")
    void onlyAdminDirectRooms() {
        ConversationResponse direct = room(RoomKind.STUDENT_PAIR, List.of(ADMIN, RECIPIENT));
        assertTrue(rule.check(new SendContext(ADMIN, direct)).isEmpty());
    }

    @Test
    @DisplayName("An outsider is refused as not a member")
    void anOutsiderIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER),
                rule.check(new SendContext(UUID.randomUUID(), room(RoomKind.ADMIN_DIRECT,
                        List.of(ADMIN, RECIPIENT)))));
    }

    @Test
    @DisplayName("The ADMIN writes in its support room")
    void theAdminWrites() {
        assertTrue(rule.check(new SendContext(ADMIN, room(RoomKind.ADMIN_DIRECT,
                List.of(ADMIN, RECIPIENT)))).isEmpty());
    }

    @Test
    @DisplayName("The contacted user may reply")
    void theRecipientReplies() {
        assertTrue(rule.check(new SendContext(RECIPIENT, room(RoomKind.ADMIN_DIRECT,
                List.of(ADMIN, RECIPIENT)))).isEmpty());
    }

    @Test
    @DisplayName("A support room without an ADMIN member is refused")
    void aSupportRoomWithoutAnAdminIsRefused() {
        when(memberRepository.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(List.of(
                member(RECIPIENT, ParticipantRole.STUDENT),
                member(UUID.randomUUID(), ParticipantRole.PROFESSOR)));

        assertEquals(Optional.of(DenialReason.NOT_ALLOWED),
                rule.check(new SendContext(RECIPIENT, room(RoomKind.ADMIN_DIRECT,
                        List.of(RECIPIENT, ADMIN)))));
    }

    private static ChatChannelMember member(final UUID userId, final ParticipantRole role) {
        return new ChatChannelMember(UUID.randomUUID(), CHANNEL, userId, role, Instant.now());
    }

    private static ConversationResponse room(final RoomKind kind, final List<UUID> members) {
        return new ConversationResponse(CHANNEL, kind, null, RoomAccess.OPEN, true, null, members);
    }
}

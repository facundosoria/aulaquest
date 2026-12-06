package com.utn.socialnotifications.chat.group;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.security.OrganizationContext;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The limits of a friend group: its title, its size, who may change it and leaving it. */
class FriendGroupServiceRulesTest {

    private static final Instant NOW = Instant.parse("2026-10-23T03:00:00Z");

    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final RequestAudience audience = mock(RequestAudience.class);
    private final FriendGroupService service = new FriendGroupService(channels, members,
            mock(GroupInvitationRepository.class), mock(ConversationService.class), new ConversationPolicy(),
            audience, mock(ChatUserBlockRepository.class), mock(ChatBellNotifier.class),
            Clock.fixed(NOW, ZoneOffset.UTC), mock(OrganizationContext.class));

    private final UUID ada = UUID.randomUUID();
    private final UUID group = UUID.randomUUID();
    private ChatChannel channel;

    @BeforeEach
    void setUp() {
        when(audience.roleOf(any())).thenReturn(ParticipantRole.STUDENT);
        channel = mock(ChatChannel.class);
        when(channel.getRoomKind()).thenReturn(RoomKind.FRIEND_GROUP);
        when(channels.findById(group)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(group, ada)).thenReturn(true);
    }

    @Test
    void aGroupNeedsARequestAShortTitleAndAtMostFiftyMembers() {
        assertThrows(InvalidChatRequestException.class, () -> service.create(ada, null));
        assertThrows(InvalidChatRequestException.class, () -> service.create(ada,
                new CreateFriendGroupRequest("x".repeat(121), List.of(UUID.randomUUID()))));
        assertThrows(InvalidChatRequestException.class, () -> service.create(ada,
                new CreateFriendGroupRequest("Amigos", people(50))));
        verify(channels, never()).saveAndFlush(any());
    }

    @Test
    void addingNeedsPeople() {
        assertThrows(InvalidChatRequestException.class, () -> service.addMembers(ada, group, null));
        assertThrows(InvalidChatRequestException.class,
                () -> service.addMembers(ada, group, new AddFriendGroupMembersRequest(List.of())));
    }

    @Test
    void onlyMembersOfAFriendGroupMayChangeIt() {
        final UUID stranger = UUID.randomUUID();
        assertThrows(ChannelAccessDeniedException.class, () -> service.leave(stranger, group));

        when(channel.getRoomKind()).thenReturn(RoomKind.GROUP);
        assertThrows(ChannelAccessDeniedException.class, () -> service.leave(ada, group));

        final UUID unknown = UUID.randomUUID();
        when(channels.findById(unknown)).thenReturn(Optional.empty());
        assertThrows(ChannelAccessDeniedException.class, () -> service.leave(ada, unknown));
    }

    @Test
    void leavingMarksTheMembershipAsLeft() {
        final ChatChannelMember membership = mock(ChatChannelMember.class);
        when(members.findByChannelIdAndUserIdAndLeftAtIsNull(group, ada)).thenReturn(Optional.of(membership));

        service.leave(ada, group);

        verify(membership).markLeft(NOW);
        verify(members).save(membership);
    }

    private static List<UUID> people(final int count) {
        final List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(UUID.randomUUID());
        }
        return ids;
    }
}

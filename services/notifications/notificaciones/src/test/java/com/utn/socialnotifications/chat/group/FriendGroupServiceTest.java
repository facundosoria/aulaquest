package com.utn.socialnotifications.chat.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@SuppressWarnings("PMD.TooManyMethods")
class FriendGroupServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-23T03:00:00Z");

    private ChatChannelRepository channels;
    private ChatChannelMemberRepository members;
    private GroupInvitationRepository invitations;
    private ConversationService conversations;
    private RequestAudience audience;
    private ChatUserBlockRepository blocks;
    private ChatBellNotifier bell;
    private FriendGroupService service;
    private final UUID ada = UUID.randomUUID();
    private final UUID bea = UUID.randomUUID();
    private final UUID ceci = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        channels = mock(ChatChannelRepository.class);
        members = mock(ChatChannelMemberRepository.class);
        invitations = mock(GroupInvitationRepository.class);
        conversations = mock(ConversationService.class);
        audience = mock(RequestAudience.class);
        blocks = mock(ChatUserBlockRepository.class);
        bell = mock(ChatBellNotifier.class);
        OrganizationContext organizations = mock(OrganizationContext.class);
        when(organizations.currentOrganizationId()).thenReturn(Organizations.ORG_A);
        service = new FriendGroupService(channels, members, invitations, conversations, new ConversationPolicy(),
                audience, blocks, bell, Clock.fixed(NOW, ZoneOffset.UTC), organizations);
        when(audience.roleOf(any())).thenReturn(ParticipantRole.STUDENT);
        when(audience.nameOf(ada)).thenReturn("Ada Pérez");
        when(channels.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(conversations.memberAccess(any(), any())).thenReturn(new ConversationResponse(
                UUID.randomUUID(), RoomKind.FRIEND_GROUP, null, null, true, null, List.of(ada)));
    }

    @Test
    void createRequiresAtLeastOneOtherMember() {
        assertThrows(InvalidChatRequestException.class,
                () -> service.create(ada, new CreateFriendGroupRequest("Amigos", List.of())));
        verify(channels, never()).saveAndFlush(any());
    }

    @Test
    void createRejectsABlockedPair() {
        when(blocks.existsByBlockerIdAndBlockedIdAndActiveTrue(ada, bea)).thenReturn(true);

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> service.create(ada, new CreateFriendGroupRequest("Amigos", List.of(bea))));
        assertEquals(DenialReason.PEER_BLOCKED, denied.reason());
        verify(channels, never()).saveAndFlush(any());
    }

    @Test
    void createJoinsOnlyTheCreatorAndInvitesTheOthers() {
        ConversationResponse response = service.create(ada, new CreateFriendGroupRequest("Estudio", List.of(bea)));

        assertEquals(RoomKind.FRIEND_GROUP, response.kind());
        ArgumentCaptor<ChatChannelMember> joined = ArgumentCaptor.forClass(ChatChannelMember.class);
        verify(members, times(1)).save(joined.capture());
        assertEquals(ada, joined.getValue().getUserId());
        GroupInvitation invitation = savedInvitation();
        assertEquals(ada, invitation.getInviterId());
        assertEquals(bea, invitation.getInviteeId());
        assertEquals(GroupInvitationStatus.PENDING, invitation.getStatus());
        verify(audience).requireListed(bea);
        verify(bell).notifyGroupInvitation(Organizations.ORG_A, bea, "Ada Pérez", "Estudio");
    }

    @Test
    void addMembersInvitesNewPeopleAndSkipsMembersAndPeopleAlreadyInvited() {
        ChatChannel group = friendGroup("Estudio");
        when(members.findByChannelIdAndLeftAtIsNull(group.getId())).thenReturn(List.of(member(group, ada)));
        when(invitations.existsByChannelIdAndInviteeIdAndStatus(group.getId(), bea, GroupInvitationStatus.PENDING))
                .thenReturn(true);

        service.addMembers(ada, group.getId(), new AddFriendGroupMembersRequest(List.of(ada, bea, ceci)));

        GroupInvitation invitation = savedInvitation();
        assertEquals(ceci, invitation.getInviteeId());
        verify(members, never()).save(any());
        verify(bell).notifyGroupInvitation(Organizations.ORG_A, ceci, "Ada Pérez", "Estudio");
    }

    @Test
    void addMembersCountsThePendingInvitationsAgainstTheSize() {
        ChatChannel group = friendGroup("Estudio");
        when(members.findByChannelIdAndLeftAtIsNull(group.getId())).thenReturn(List.of(member(group, ada)));
        when(invitations.countByChannelIdAndStatus(group.getId(), GroupInvitationStatus.PENDING))
                .thenReturn((long) FriendGroupService.MAX_MEMBERS - 1);

        assertThrows(InvalidChatRequestException.class,
                () -> service.addMembers(ada, group.getId(), new AddFriendGroupMembersRequest(List.of(ceci))));
        verify(invitations, never()).save(any());
    }

    @Test
    void pendingInvitationsNameTheGroupAndTheInviter() {
        ChatChannel group = friendGroup("Estudio");
        GroupInvitation invitation = new GroupInvitation(UUID.randomUUID(), group.getId(), ada, bea, NOW);
        when(invitations.findByInviteeIdAndStatusOrderByInvitedAtDesc(bea, GroupInvitationStatus.PENDING))
                .thenReturn(List.of(invitation));

        List<GroupInvitationResponse> pending = service.pendingInvitations(bea);

        assertEquals(List.of(new GroupInvitationResponse(invitation.getId(), group.getId(), "Estudio", ada,
                "Ada Pérez", NOW)), pending);
    }

    @Test
    void pendingInvitationsNameEveryGroupWithOneQuery() {
        ChatChannel estudio = friendGroup("Estudio");
        ChatChannel parcial = friendGroup("Parcial");
        GroupInvitation first = new GroupInvitation(UUID.randomUUID(), estudio.getId(), ada, bea, NOW);
        GroupInvitation second = new GroupInvitation(UUID.randomUUID(), parcial.getId(), ada, bea, NOW);
        GroupInvitation third = new GroupInvitation(UUID.randomUUID(), estudio.getId(), ceci, bea, NOW);
        when(invitations.findByInviteeIdAndStatusOrderByInvitedAtDesc(bea, GroupInvitationStatus.PENDING))
                .thenReturn(List.of(first, second, third));
        when(channels.findAllById(List.of(estudio.getId(), parcial.getId())))
                .thenReturn(List.of(estudio, parcial));

        List<GroupInvitationResponse> pending = service.pendingInvitations(bea);

        assertEquals(List.of("Estudio", "Parcial", "Estudio"),
                pending.stream().map(GroupInvitationResponse::groupTitle).toList());
        verify(channels, times(1)).findAllById(any());
        verify(channels, never()).findById(any());
    }

    @Test
    void noPendingInvitationsReadNoGroup() {
        when(invitations.findByInviteeIdAndStatusOrderByInvitedAtDesc(bea, GroupInvitationStatus.PENDING))
                .thenReturn(List.of());

        assertEquals(List.of(), service.pendingInvitations(bea));
        verify(channels, never()).findAllById(any());
    }

    @Test
    void acceptJoinsTheGroupAndAnswersTheInvitation() {
        ChatChannel group = friendGroup("Estudio");
        GroupInvitation invitation = pendingFor(group, bea);
        when(members.findByChannelIdAndLeftAtIsNull(group.getId())).thenReturn(List.of(member(group, ada)));

        service.accept(bea, invitation.getId());

        ArgumentCaptor<ChatChannelMember> joined = ArgumentCaptor.forClass(ChatChannelMember.class);
        verify(members).save(joined.capture());
        assertEquals(bea, joined.getValue().getUserId());
        assertEquals(GroupInvitationStatus.ACCEPTED, invitation.getStatus());
        assertEquals(NOW, invitation.getDecidedAt());
        verify(conversations).memberAccess(group.getId(), bea);
    }

    @Test
    void acceptRefusesWhenTheInvitedPersonAndAMemberBlockEachOther() {
        ChatChannel group = friendGroup("Estudio");
        GroupInvitation invitation = pendingFor(group, bea);
        when(members.findByChannelIdAndLeftAtIsNull(group.getId())).thenReturn(List.of(member(group, ada)));
        when(blocks.existsByBlockerIdAndBlockedIdAndActiveTrue(bea, ada)).thenReturn(true);

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> service.accept(bea, invitation.getId()));
        assertEquals(DenialReason.PEER_BLOCKED, denied.reason());
        verify(members, never()).save(any());
        assertEquals(GroupInvitationStatus.PENDING, invitation.getStatus());
    }

    @Test
    void nobodyButTheInvitedPersonAnswersTheInvitation() {
        GroupInvitation invitation = pendingFor(friendGroup("Estudio"), bea);

        assertThrows(GroupInvitationNotFoundException.class, () -> service.accept(ceci, invitation.getId()));
        assertThrows(GroupInvitationNotFoundException.class, () -> service.decline(ceci, invitation.getId()));
        assertEquals(GroupInvitationStatus.PENDING, invitation.getStatus());
    }

    @Test
    void anAnsweredInvitationCannotBeAnsweredAgain() {
        GroupInvitation invitation = pendingFor(friendGroup("Estudio"), bea);
        invitation.decline(NOW);

        assertThrows(GroupInvitationDecidedException.class, () -> service.accept(bea, invitation.getId()));
        assertThrows(GroupInvitationDecidedException.class, () -> service.decline(bea, invitation.getId()));
    }

    @Test
    void declineAnswersTheInvitationWithoutJoining() {
        GroupInvitation invitation = pendingFor(friendGroup("Estudio"), bea);

        service.decline(bea, invitation.getId());

        assertEquals(GroupInvitationStatus.DECLINED, invitation.getStatus());
        verify(invitations).save(invitation);
        verify(members, never()).save(any());
    }

    private ChatChannel friendGroup(final String title) {
        ChatChannel group = ChatChannel.fromPlan(UUID.randomUUID(), title, new ConversationPolicy().friendGroup(),
                null, NOW, Organizations.ORG_A);
        when(channels.findById(group.getId())).thenReturn(Optional.of(group));
        when(channels.findAllById(List.of(group.getId()))).thenReturn(List.of(group));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(eq(group.getId()), eq(ada))).thenReturn(true);
        return group;
    }

    private GroupInvitation pendingFor(final ChatChannel group, final UUID invitee) {
        GroupInvitation invitation = new GroupInvitation(UUID.randomUUID(), group.getId(), ada, invitee, NOW);
        when(invitations.findById(invitation.getId())).thenReturn(Optional.of(invitation));
        return invitation;
    }

    private static ChatChannelMember member(final ChatChannel group, final UUID userId) {
        return new ChatChannelMember(UUID.randomUUID(), group.getId(), userId, ParticipantRole.STUDENT, NOW);
    }

    private GroupInvitation savedInvitation() {
        ArgumentCaptor<GroupInvitation> saved = ArgumentCaptor.forClass(GroupInvitation.class);
        verify(invitations).save(saved.capture());
        return saved.getValue();
    }
}

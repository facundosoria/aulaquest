package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.admin.AdminChatAuditService;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.ConversationPolicy;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.chat.dto.ConversationPage;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChannelLastMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.teacher.TeacherStudentRelationshipService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

class ConversationServicePaginationTest {

    private ChatChannelRepository channelRepository;
    private ChatChannelMemberRepository memberRepository;
    private ChatChannelMuteRepository muteRepository;
    private ChatMessageRepository messageRepository;
    private ConversationService service;

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        channelRepository = mock(ChatChannelRepository.class);
        memberRepository = mock(ChatChannelMemberRepository.class);
        muteRepository = mock(ChatChannelMuteRepository.class);
        messageRepository = mock(ChatMessageRepository.class);
        TeacherStudentRelationshipService teacherStudents = mock(TeacherStudentRelationshipService.class);
        AdminChatAuditService audit = mock(AdminChatAuditService.class);
        UserDirectoryService directory = mock(UserDirectoryService.class);

        service = new ConversationService(
                new ConversationPolicy(),
                channelRepository,
                memberRepository,
                muteRepository,
                teacherStudents,
                audit,
                directory,
                messageRepository
        );
    }

    @Test
    @DisplayName("list paginates channels and resolves mute status")
    void listPaginatesAndMapsResponse() {
        UUID channelId = UUID.randomUUID();
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getId()).thenReturn(channelId);
        when(channel.getRoomKind()).thenReturn(RoomKind.STUDENT_PAIR);
        when(channel.getCourseId()).thenReturn(null);
        when(channel.toRoomAccess()).thenReturn(RoomAccess.OPEN);
        when(channel.getArchiveEffect()).thenReturn(ArchiveEffect.UNTOUCHED);
        when(channel.isAiInteractionsPreserved()).thenReturn(false);
        when(channel.isPendingModerationKept()).thenReturn(false);

        ChatChannelMember member = new ChatChannelMember(UUID.randomUUID(), channelId, userId,
                ParticipantRole.STUDENT, Instant.now());
        when(memberRepository.findByChannelIdInAndLeftAtIsNull(any())).thenReturn(List.of(member));
        when(muteRepository.findMutedChannelIds(userId)).thenReturn(List.of(channelId));

        Pageable expectedPageable = PageRequest.of(0, 20);
        Page<ChatChannel> pageResult = new PageImpl<>(List.of(channel), expectedPageable, 1);
        when(channelRepository.findVisibleForMember(eq(userId), eq(expectedPageable))).thenReturn(pageResult);

        ConversationPage result = service.list(userId, 0, 20);

        assertEquals(0, result.page());
        assertEquals(20, result.size());
        assertEquals(1, result.totalElements());
        assertEquals(1, result.totalPages());
        assertEquals(1, result.content().size());
        assertEquals(channelId, result.content().get(0).id());
        assertTrue(result.content().get(0).muted());
        assertTrue(result.content().get(0).canWrite());

        verify(channelRepository).findVisibleForMember(userId, expectedPageable);
    }

    @Test
    @DisplayName("list normalizes negative page and negative size")
    void listNormalizesNegativePageAndSize() {
        when(muteRepository.findMutedChannelIds(userId)).thenReturn(List.of());
        Pageable expectedPageable = PageRequest.of(0, 1);
        Page<ChatChannel> emptyPage = new PageImpl<>(List.of(), expectedPageable, 0);
        when(channelRepository.findVisibleForMember(eq(userId), eq(expectedPageable))).thenReturn(emptyPage);

        ConversationPage result = service.list(userId, -3, -10);

        assertEquals(0, result.page());
        assertEquals(1, result.size());
        assertEquals(0, result.totalElements());
        assertEquals(0, result.totalPages());
        assertTrue(result.content().isEmpty());

        verify(channelRepository).findVisibleForMember(userId, expectedPageable);
    }

    @Test
    @DisplayName("list tells when each room last had a message, and null for a room without one")
    void listCarriesTheTimeOfTheNewestMessage() {
        UUID quietId = UUID.randomUUID();
        UUID busyId = UUID.randomUUID();
        ChatChannel quiet = openChannel(quietId);
        ChatChannel busy = openChannel(busyId);
        Instant newest = Instant.parse("2026-11-06T18:30:00Z");
        when(memberRepository.findByChannelIdInAndLeftAtIsNull(any())).thenReturn(List.of());
        when(muteRepository.findMutedChannelIds(userId)).thenReturn(List.of());
        when(messageRepository.findLastMessageTimes(List.of(quietId, busyId)))
                .thenReturn(List.of(new ChannelLastMessage(busyId, newest)));
        Pageable expectedPageable = PageRequest.of(0, 20);
        when(channelRepository.findVisibleForMember(eq(userId), eq(expectedPageable)))
                .thenReturn(new PageImpl<>(List.of(quiet, busy), expectedPageable, 2));

        ConversationPage result = service.list(userId, 0, 20);

        assertNull(result.content().get(0).lastMessageAt());
        assertEquals(newest, result.content().get(1).lastMessageAt());
        verify(messageRepository).findLastMessageTimes(List.of(quietId, busyId));
    }

    @Test
    @DisplayName("an empty page asks nothing about messages")
    void anEmptyPageAsksNothingAboutMessages() {
        when(muteRepository.findMutedChannelIds(userId)).thenReturn(List.of());
        Pageable expectedPageable = PageRequest.of(0, 20);
        when(channelRepository.findVisibleForMember(eq(userId), eq(expectedPageable)))
                .thenReturn(new PageImpl<>(List.of(), expectedPageable, 0));

        service.list(userId, 0, 20);

        org.mockito.Mockito.verifyNoInteractions(messageRepository);
    }

    private ChatChannel openChannel(final UUID channelId) {
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getId()).thenReturn(channelId);
        when(channel.getRoomKind()).thenReturn(RoomKind.STUDENT_PAIR);
        when(channel.toRoomAccess()).thenReturn(RoomAccess.OPEN);
        when(channel.getArchiveEffect()).thenReturn(ArchiveEffect.UNTOUCHED);
        return channel;
    }
}

package com.utn.socialnotifications.chat.read;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository.MemberReadState;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

class ChatReadStateServiceTest {

    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final ChatMessageReceiptRepository receipts = mock(ChatMessageReceiptRepository.class);
    private final ChatReadStateService service = new ChatReadStateService(channels, members, receipts);

    @Test
    void returnsEveryMemberWithTheirLastReadInstant() {
        final UUID channelId = UUID.randomUUID();
        final UUID reader = UUID.randomUUID();
        final UUID silent = UUID.randomUUID();
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getId()).thenReturn(channelId);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, reader)).thenReturn(true);
        final ChatChannelMember first = mock(ChatChannelMember.class);
        when(first.getUserId()).thenReturn(reader);
        final ChatChannelMember second = mock(ChatChannelMember.class);
        when(second.getUserId()).thenReturn(silent);
        when(members.findByChannelIdAndLeftAtIsNull(eq(channelId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(first, second)));
        final MemberReadState row = mock(MemberReadState.class);
        final Instant readAt = Instant.parse("2026-10-25T12:00:00Z");
        when(row.getUserId()).thenReturn(reader);
        when(row.getLastReadAt()).thenReturn(readAt);
        when(receipts.findLastReadByChannelAndUserIds(eq(channelId), any())).thenReturn(List.of(row));

        final ChannelReadStateResponse response = service.read(channelId, reader);

        assertEquals(2, response.members().size());
        assertEquals(readAt, response.members().get(0).lastReadAt());
        assertNull(response.members().get(1).lastReadAt());
        assertEquals(2, response.totalElements());
    }
}

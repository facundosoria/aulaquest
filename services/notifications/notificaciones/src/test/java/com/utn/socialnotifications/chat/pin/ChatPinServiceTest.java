package com.utn.socialnotifications.chat.pin;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatPinServiceTest {

    private final ChatChannelPinRepository pins = mock(ChatChannelPinRepository.class);
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatPinService service = new ChatPinService(pins, channels, members, messages,
            Clock.fixed(Instant.parse("2026-10-25T12:00:00Z"), ZoneOffset.UTC));

    @Test
    void rejectsAFourthPin() {
        final UUID channelId = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final UUID userId = UUID.randomUUID();
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getType()).thenReturn(ChannelType.COURSE_GROUP);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findByIdForUpdate(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)).thenReturn(true);
        final ChatMessage message = mock(ChatMessage.class);
        when(message.getId()).thenReturn(messageId);
        when(message.getChannelId()).thenReturn(channelId);
        when(message.getModerationStatus()).thenReturn(ModerationStatus.ALLOWED);
        when(message.isHiddenFromRoom()).thenReturn(false);
        when(messages.findById(messageId)).thenReturn(Optional.of(message));
        when(pins.findByChannelIdAndMessageId(channelId, messageId)).thenReturn(Optional.empty());
        when(pins.countByChannelId(channelId)).thenReturn((long) ChatPinService.MAX_PINS);

        assertThrows(ChatPinLimitReachedException.class, () -> service.pin(channelId, messageId, userId));
    }
}

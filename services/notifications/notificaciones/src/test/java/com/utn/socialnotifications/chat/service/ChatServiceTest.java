package com.utn.socialnotifications.chat.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Sending is tested where it lives: the author role in {@code MessageWriterTest}, the author taken from
 * the gateway header in {@code MessageHttpTest} and {@code LegacySendEndpointTest}, the blocked
 * message stored and published in {@code SendMessageUseCaseTest} and {@code MessageModerationHttpTest},
 * and a message moderation kept out of the room never announced live in {@code SendMessageUseCaseTest}
 * and {@code LiveMessageFanoutTest}.
 */
class ChatServiceTest {

    private ChatChannelRepository channelRepository;
    private ChatChannelMemberRepository memberRepository;
    private ChatService chatService;

    @BeforeEach
    void setUp() {
        channelRepository = mock(ChatChannelRepository.class);
        memberRepository = mock(ChatChannelMemberRepository.class);
        chatService = new ChatService(channelRepository, memberRepository);
    }

    @Test
    void listsOnlyTheChannelsTheCallerBelongsTo() {
        UUID userId = UUID.randomUUID();

        chatService.listChannels(userId);

        verify(channelRepository).findAllForMember(userId);
        // Listing every channel on the platform is what this endpoint used to do.
        verify(channelRepository, never()).findAll();
    }
}

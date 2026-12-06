package com.utn.socialnotifications.chat.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.dto.ChatChannelPage;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.service.ChatService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

class ChatChannelPaginationTest {

    private ChatService chatService;
    private SendMessageUseCase sendPath;
    private ChatController controller;

    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        chatService = mock(ChatService.class);
        sendPath = mock(SendMessageUseCase.class);
        controller = new ChatController(chatService, sendPath);
    }

    @Test
    @DisplayName("listChannels usa page 0 y default size 20")
    void defaultPaginationParameters() {
        ChatChannelPage expected = new ChatChannelPage(List.of(), 0, 20, 0, 0);
        when(chatService.listChannels(eq(userId), eq(0), eq(20))).thenReturn(expected);

        ChatChannelPage actual = controller.listChannels(userId, 0, 20);

        assertEquals(expected, actual);
        verify(chatService).listChannels(userId, 0, 20);
    }

    @Test
    @DisplayName("listChannels respeta los parámetros page y size enviados")
    void customPaginationParameters() {
        ChatChannelPage expected = new ChatChannelPage(List.of(), 2, 50, 150, 3);
        when(chatService.listChannels(eq(userId), eq(2), eq(50))).thenReturn(expected);

        ChatChannelPage actual = controller.listChannels(userId, 2, 50);

        assertEquals(expected, actual);
        verify(chatService).listChannels(userId, 2, 50);
    }

    @Test
    @DisplayName("listChannels normaliza page negativo a 0")
    void negativePageNormalizedToZero() {
        ChatChannelPage expected = new ChatChannelPage(List.of(), 0, 20, 0, 0);
        when(chatService.listChannels(eq(userId), eq(0), eq(20))).thenReturn(expected);

        ChatChannelPage actual = controller.listChannels(userId, -5, 20);

        assertEquals(expected, actual);
        verify(chatService).listChannels(userId, 0, 20);
    }

    @Test
    @DisplayName("listChannels limita size al máximo permitido de 100")
    void sizeCappedAtMaximum() {
        ChatChannelPage expected = new ChatChannelPage(List.of(), 0, 100, 0, 0);
        when(chatService.listChannels(eq(userId), eq(0), eq(100))).thenReturn(expected);

        ChatChannelPage actual = controller.listChannels(userId, 0, 500);

        assertEquals(expected, actual);
        verify(chatService).listChannels(userId, 0, 100);
    }

    @Test
    @DisplayName("listChannels normaliza size <= 0 a mínimo 1")
    void zeroOrNegativeSizeNormalizedToOne() {
        ChatChannelPage expected = new ChatChannelPage(List.of(), 0, 1, 0, 0);
        when(chatService.listChannels(eq(userId), eq(0), eq(1))).thenReturn(expected);

        ChatChannelPage actualZero = controller.listChannels(userId, 0, 0);
        assertEquals(expected, actualZero);
        verify(chatService).listChannels(userId, 0, 1);

        ChatChannelPage actualNeg = controller.listChannels(userId, 0, -10);
        assertEquals(expected, actualNeg);
    }

    @Test
    @DisplayName("ChatService delega paginación al repositorio evitando cargar todos los canales en memoria")
    void chatServiceDelegatesPaginationToRepository() {
        ChatChannelRepository channelRepo = mock(ChatChannelRepository.class);
        ChatChannelMemberRepository memberRepo = mock(ChatChannelMemberRepository.class);
        ChatService realService = new ChatService(channelRepo, memberRepo);

        ChatChannel channel1 = mock(ChatChannel.class);
        ChatChannel channel2 = mock(ChatChannel.class);
        Pageable expectedPageable = PageRequest.of(1, 10);
        Page<ChatChannel> repoPage = new PageImpl<>(List.of(channel1, channel2), expectedPageable, 45);

        when(channelRepo.findVisibleForMember(userId, expectedPageable)).thenReturn(repoPage);

        ChatChannelPage result = realService.listChannels(userId, 1, 10);

        assertEquals(2, result.content().size());
        assertEquals(1, result.page());
        assertEquals(10, result.size());
        assertEquals(45, result.totalElements());
        assertEquals(5, result.totalPages());
        verify(channelRepo).findVisibleForMember(userId, expectedPageable);
    }

    @Test
    @DisplayName("ChatService con índice de página muy grande no causa overflow y devuelve página vacía")
    void chatServiceHandlesExtremelyLargePageWithoutOverflow() {
        ChatChannelRepository channelRepo = mock(ChatChannelRepository.class);
        ChatChannelMemberRepository memberRepo = mock(ChatChannelMemberRepository.class);
        ChatService realService = new ChatService(channelRepo, memberRepo);

        int hugePage = Integer.MAX_VALUE;
        Pageable expectedPageable = PageRequest.of(hugePage, 20);
        Page<ChatChannel> emptyRepoPage = new PageImpl<>(List.of(), expectedPageable, 5);

        when(channelRepo.findVisibleForMember(userId, expectedPageable)).thenReturn(emptyRepoPage);

        ChatChannelPage result = realService.listChannels(userId, hugePage, 20);

        assertTrue(result.content().isEmpty());
        assertEquals(hugePage, result.page());
        assertEquals(5, result.totalElements());
        assertEquals(1, result.totalPages());
    }

    @Test
    @DisplayName("ChatService con 0 canales devuelve 0 total_pages y lista vacía")
    void chatServiceWithZeroChannelsReturnsZeroPages() {
        ChatChannelRepository channelRepo = mock(ChatChannelRepository.class);
        ChatChannelMemberRepository memberRepo = mock(ChatChannelMemberRepository.class);
        ChatService realService = new ChatService(channelRepo, memberRepo);

        Pageable expectedPageable = PageRequest.of(0, 20);
        Page<ChatChannel> emptyRepoPage = new PageImpl<>(List.of(), expectedPageable, 0);
        when(channelRepo.findVisibleForMember(any(), any())).thenReturn(emptyRepoPage);

        ChatChannelPage page = realService.listChannels(userId, 0, 20);

        assertTrue(page.content().isEmpty());
        assertEquals(0, page.totalElements());
        assertEquals(0, page.totalPages());
    }
}

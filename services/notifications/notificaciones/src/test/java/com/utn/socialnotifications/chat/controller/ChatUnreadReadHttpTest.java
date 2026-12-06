package com.utn.socialnotifications.chat.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.dto.UnreadBreakdown;
import com.utn.socialnotifications.chat.live.ChatBadgeService;
import com.utn.socialnotifications.chat.live.ChatUnreadCounterService;
import com.utn.socialnotifications.chat.request.MessageRequestQueries;
import com.utn.socialnotifications.chat.request.RequestCountsResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatUnreadReadHttpTest {

    private static final UUID CHANNEL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID READER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @Test
    void markingAChannelReadReturnsTheBadgeThatRemains() throws Exception {
        ChatUnreadCounterService counters = mock(ChatUnreadCounterService.class);
        when(counters.markReadForMember(READER, CHANNEL)).thenReturn(true);
        when(counters.unreadOf(READER)).thenReturn(new UnreadBreakdown(0, List.of()));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ChatUnreadController(new ChatBadgeService(counters, requests(0, 0)))).build();

        mockMvc.perform(post("/api/notifications/chat/channels/" + CHANNEL + "/read").header("X-User-Id", READER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        verify(counters).markReadForMember(READER, CHANNEL);
    }

    @Test
    void somebodyWhoIsNotAMemberIsRefused() throws Exception {
        ChatUnreadCounterService counters = mock(ChatUnreadCounterService.class);
        when(counters.markReadForMember(READER, CHANNEL)).thenReturn(false);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ChatUnreadController(new ChatBadgeService(counters, requests(0, 0)))).build();

        mockMvc.perform(post("/api/notifications/chat/channels/" + CHANNEL + "/read").header("X-User-Id", READER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("NOT_A_MEMBER"));

        verify(counters, never()).unreadOf(READER);
    }

    @Test
    void theBadgeAddsTheInboxRequestsButNotTheSpam() throws Exception {
        ChatUnreadCounterService counters = mock(ChatUnreadCounterService.class);
        when(counters.unreadOf(READER)).thenReturn(new UnreadBreakdown(3, List.of(new UnreadBreakdown.ChannelUnread(CHANNEL, 3))));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(
                new ChatUnreadController(new ChatBadgeService(counters, requests(2, 5)))).build();

        mockMvc.perform(get("/api/notifications/chat/unread").header("X-User-Id", READER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.messages").value(3))
                .andExpect(jsonPath("$.requests_inbox").value(2))
                .andExpect(jsonPath("$.requests_spam").value(5))
                .andExpect(jsonPath("$.channels[0].channelId").value(CHANNEL.toString()));
    }

    private static MessageRequestQueries requests(final long inbox, final long spam) {
        MessageRequestQueries queries = mock(MessageRequestQueries.class);
        when(queries.counts(READER)).thenReturn(new RequestCountsResponse(inbox, spam));
        return queries;
    }
}

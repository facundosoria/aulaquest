package com.utn.socialnotifications.chat.channel;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The history around a message, the page a mention notification opens (HU3/16).
 */
@DisplayName("HU3/16 — History around a message")
class CourseChannelAroundControllerTest {

    private static final String HISTORY = "/api/notifications/chat/channels/{channelId}/messages";

    private CourseChannelService service;
    private OrganizationResourceGuard organizationGuard;
    private MockMvc mockMvc;
    private UUID channelId;
    private UUID userId;
    private UUID messageId;

    @BeforeEach
    void setUp() {
        service = mock(CourseChannelService.class);
        organizationGuard = mock(OrganizationResourceGuard.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CourseChannelController(service, organizationGuard))
                .setControllerAdvice(new ConversationExceptionHandler())
                .build();
        channelId = UUID.randomUUID();
        userId = UUID.randomUUID();
        messageId = UUID.randomUUID();
    }

    @Test
    @DisplayName("around asks the page centred on the message, with the people each line mentions")
    void aroundAsksThePageCentredOnTheMessage() throws Exception {
        UUID bruno = UUID.randomUUID();
        when(service.around(channelId, userId, null, messageId, 31)).thenReturn(new ChannelMessagePage(
                List.of(new ChannelMessageResponse(messageId, userId, AuthorRole.STUDENT, "@Bruno mirá",
                        Instant.parse("2026-10-14T12:00:00Z"), List.of(bruno))), null));

        mockMvc.perform(get(HISTORY, channelId).header("X-User-Id", userId)
                        .param("around", messageId.toString()).param("size", "31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].id").value(messageId.toString()))
                .andExpect(jsonPath("$.messages[0].mentions[0]").value(bruno.toString()));
        verify(service, never()).history(any(), any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("a page around a message never exceeds 31 lines, even by default")
    void thePageAroundIsCappedAt31() throws Exception {
        when(service.around(eq(channelId), eq(userId), any(), eq(messageId), anyInt()))
                .thenReturn(new ChannelMessagePage(List.of(), null));

        mockMvc.perform(get(HISTORY, channelId).header("X-User-Id", userId).param("around", messageId.toString()))
                .andExpect(status().isOk());
        mockMvc.perform(get(HISTORY, channelId).header("X-User-Id", userId)
                        .param("around", messageId.toString()).param("size", "500"))
                .andExpect(status().isOk());

        verify(service, org.mockito.Mockito.times(2)).around(channelId, userId, null, messageId, 31);
    }

    @Test
    @DisplayName("a message that is not a line of the channel is a 404")
    void anUnknownMessageIsANotFound() throws Exception {
        when(service.around(eq(channelId), eq(userId), any(), eq(messageId), anyInt()))
                .thenThrow(new ChannelMessageNotFoundException());

        mockMvc.perform(get(HISTORY, channelId).header("X-User-Id", userId).param("around", messageId.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("without around, the history keeps reading the newest lines")
    void withoutAroundTheHistoryIsUnchanged() throws Exception {
        when(service.history(eq(channelId), eq(userId), any(), any(), eq(50)))
                .thenReturn(new ChannelMessagePage(List.of(), null));

        mockMvc.perform(get(HISTORY, channelId).header("X-User-Id", userId))
                .andExpect(status().isOk());

        verify(service, never()).around(any(), any(), any(), any(), anyInt());
    }
}

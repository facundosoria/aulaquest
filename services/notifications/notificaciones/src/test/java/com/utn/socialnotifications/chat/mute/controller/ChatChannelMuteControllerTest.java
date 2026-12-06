package com.utn.socialnotifications.chat.mute.controller;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.mute.service.ChatChannelMuteService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.support.WireMockMvc;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class ChatChannelMuteControllerTest {

    private final ChatChannelMuteService service = mock(ChatChannelMuteService.class);
    private final MockMvc mvc = WireMockMvc.standalone(new ChatChannelMuteController(service))
            .addPlaceholderValue("app.chat.api-path", "/api/notifications/chat")
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    private final UUID userId = UUID.randomUUID();
    private final UUID channelId = UUID.randomUUID();
    private final UUID otherChannelId = UUID.randomUUID();

    @Test
    @DisplayName("PUT /channels/{channelId}/mute silences channel and returns 200 OK")
    void muteChannelReturns200() throws Exception {
        when(service.change(channelId, userId, true)).thenReturn(true);

        mvc.perform(put("/api/notifications/chat/channels/{channelId}/mute", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "muted": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.muted").value(true));

        verify(service).change(channelId, userId, true);
    }

    @Test
    @DisplayName("PUT /mutes/{channelId} alias unsilences channel and returns 200 OK")
    void muteAliasUnmuteReturns200() throws Exception {
        when(service.change(channelId, userId, false)).thenReturn(false);

        mvc.perform(put("/api/notifications/chat/mutes/{channelId}", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "muted": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.muted").value(false));

        verify(service).change(channelId, userId, false);
    }

    @Test
    @DisplayName("PUT /channels/{channelId}/mute without muted field returns 400 VALIDATION_ERROR")
    void muteWithoutMutedFieldReturns400() throws Exception {
        mvc.perform(put("/api/notifications/chat/channels/{channelId}/mute", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'muted')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("PUT /channels/{channelId}/mute with null muted field returns 400 VALIDATION_ERROR")
    void muteWithNullMutedFieldReturns400() throws Exception {
        mvc.perform(put("/api/notifications/chat/channels/{channelId}/mute", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "muted": null
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'muted')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("DELETE /channels/{channelId}/mute reactivates channel and returns 204 No Content")
    void unmuteChannelReturns204() throws Exception {
        when(service.change(channelId, userId, false)).thenReturn(false);

        mvc.perform(delete("/api/notifications/chat/channels/{channelId}/mute", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString()))
                .andExpect(status().isNoContent());

        verify(service).change(channelId, userId, false);
    }

    @Test
    @DisplayName("DELETE /mutes/{channelId} alias reactivates channel and returns 204 No Content")
    void unmuteAliasReturns204() throws Exception {
        when(service.change(channelId, userId, false)).thenReturn(false);

        mvc.perform(delete("/api/notifications/chat/mutes/{channelId}", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString()))
                .andExpect(status().isNoContent());

        verify(service).change(channelId, userId, false);
    }

    @Test
    @DisplayName("GET /channels/mutes returns list of muted channel UUIDs")
    void listMutedChannelsReturns200() throws Exception {
        when(service.listMuted(userId)).thenReturn(List.of(channelId, otherChannelId));

        mvc.perform(get("/api/notifications/chat/channels/mutes")
                        .header(IdentityHeaders.USER_ID, userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0]").value(channelId.toString()))
                .andExpect(jsonPath("$[1]").value(otherChannelId.toString()));

        verify(service).listMuted(userId);
    }

    @Test
    @DisplayName("GET /mutes alias returns list of muted channel UUIDs")
    void listMutesAliasReturns200() throws Exception {
        when(service.listMuted(userId)).thenReturn(List.of(channelId));

        mvc.perform(get("/api/notifications/chat/mutes")
                        .header(IdentityHeaders.USER_ID, userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0]").value(channelId.toString()));

        verify(service).listMuted(userId);
    }

    @Test
    @DisplayName("PUT without X-User-Id header returns 400 Bad Request")
    void muteWithoutIdentityHeaderReturns400() throws Exception {
        mvc.perform(put("/api/notifications/chat/channels/{channelId}/mute", channelId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "muted": true
                                }
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("PUT with malformed channel UUID returns 400 Bad Request")
    void muteWithMalformedChannelIdReturns400() throws Exception {
        mvc.perform(put("/api/notifications/chat/channels/not-a-valid-uuid/mute")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "muted": true
                                }
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }
}

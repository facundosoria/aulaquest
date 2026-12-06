package com.utn.socialnotifications.chat.broadcast;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatBroadcastControllerTest {

    private final ChatBroadcastService service = mock(ChatBroadcastService.class);
    private MockMvc mvc;
    private UsernamePasswordAuthenticationToken authentication;
    private UUID sender;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ChatBroadcastController(service)).build();
        sender = UUID.randomUUID();
        authentication = new UsernamePasswordAuthenticationToken(sender, null,
                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")));
    }

    @Test
    void createPassesTheIdempotencyHeaderToTheService() throws Exception {
        when(service.broadcast(eq(sender), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A), any(), eq("key")))
                .thenReturn(new BroadcastResponse(UUID.randomUUID(), "Aviso", Instant.now(), 1,
                        List.of(), null));

        mvc.perform(post("/api/notifications/chat/broadcasts")
                        .principal(authentication)
                        .header("X-User-Id", sender.toString())
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("Idempotency-Key", "key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Aviso\",\"body\":\"Hola\",\"recipients\":[]}"))
                .andExpect(status().isCreated());

        verify(service).broadcast(eq(sender), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A), any(), eq("key"));
    }

    @Test
    void appendPassesTheIdempotencyHeaderToTheService() throws Exception {
        final UUID broadcastId = UUID.randomUUID();
        when(service.appendMessage(eq(sender), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A), eq(broadcastId), any(),
                eq("append-key"))).thenReturn(new BroadcastMessageResponse(broadcastId,
                UUID.randomUUID(), "Hola", Instant.now(), 1, 1, 0, List.of()));

        mvc.perform(post("/api/notifications/chat/broadcasts/" + broadcastId + "/messages")
                        .principal(authentication)
                        .header("X-User-Id", sender.toString())
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("Idempotency-Key", "append-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Hola\"}"))
                .andExpect(status().isCreated());

        verify(service).appendMessage(eq(sender), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A), eq(broadcastId), any(),
                eq("append-key"));
    }

    @Test
    void detailMessagesHistoryAndDeleteAreWired() throws Exception {
        final UUID broadcastId = UUID.randomUUID();
        when(service.detail(sender, broadcastId)).thenReturn(new BroadcastDetail(broadcastId, "Aviso",
                Instant.now(), 0, List.of(), 0, List.of()));
        when(service.messagePage(sender, broadcastId, 0, 20)).thenReturn(
                new BroadcastMessagePage(List.of(), 0, 20, 0, 0));
        when(service.history(sender, 0, 20)).thenReturn(new BroadcastPage(List.of(), 0, 20, 0, 0));

        mvc.perform(get("/api/notifications/chat/broadcasts/" + broadcastId)
                        .principal(authentication).header("X-User-Id", sender.toString()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/notifications/chat/broadcasts/" + broadcastId + "/messages")
                        .principal(authentication).header("X-User-Id", sender.toString()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/notifications/chat/broadcasts")
                        .principal(authentication).header("X-User-Id", sender.toString()))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/notifications/chat/broadcasts/" + broadcastId)
                        .principal(authentication).header("X-User-Id", sender.toString()))
                .andExpect(status().isNoContent());

        verify(service).delete(sender, broadcastId);
    }
}

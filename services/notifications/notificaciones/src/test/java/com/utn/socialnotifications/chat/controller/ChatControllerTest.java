package com.utn.socialnotifications.chat.controller;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.message.MessageExceptionHandler;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.service.ChatService;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.support.WireMockMvc;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class ChatControllerTest {

    private final ChatService chatService = mock(ChatService.class);
    private final SendMessageUseCase sendPath = mock(SendMessageUseCase.class);
    private final MockMvc mvc = WireMockMvc.standalone(new ChatController(chatService, sendPath))
            .addPlaceholderValue("app.chat.api-path", "/api/notifications/chat")
            .setControllerAdvice(new MessageExceptionHandler(), new GlobalExceptionHandler())
            .build();

    private final UUID userId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();

    @Test
    @DisplayName("POST /messages with valid payload returns 202 Accepted")
    void sendMessageWithValidPayloadReturns202() throws Exception {
        ChatMessage stored = mock(ChatMessage.class);
        when(stored.getChannelId()).thenReturn(roomId);
        when(stored.getAuthorId()).thenReturn(userId);
        when(stored.getContent()).thenReturn("Hello world");
        when(sendPath.send(any(SendMessageCommand.class))).thenReturn(stored);

        mvc.perform(post("/api/notifications/chat/messages")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "room_id": "%s",
                                  "body": "Hello world"
                                }
                                """.formatted(roomId)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.room_id").value(roomId.toString()))
                .andExpect(jsonPath("$.author_id").value(userId.toString()))
                .andExpect(jsonPath("$.body").value("Hello world"))
                .andExpect(jsonPath("$.blocked").value(false));

        verify(sendPath).send(any(SendMessageCommand.class));
    }

    @Test
    @DisplayName("POST /messages without room_id returns 400 VALIDATION_ERROR")
    void sendMessageWithoutRoomIdReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/messages")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "body": "Hello world"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'room_id')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(sendPath);
    }

    @Test
    @DisplayName("POST /messages with blank body returns 400 VALIDATION_ERROR")
    void sendMessageWithBlankBodyReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/messages")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "room_id": "%s",
                                  "body": "   "
                                }
                                """.formatted(roomId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'body')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(sendPath);
    }

    @Test
    @DisplayName("POST /messages with body exceeding 2000 chars returns 400 VALIDATION_ERROR")
    void sendMessageWithBodyExceeding2000CharsReturns400() throws Exception {
        String longBody = "A".repeat(2001);
        mvc.perform(post("/api/notifications/chat/messages")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "room_id": "%s",
                                  "body": "%s"
                                }
                                """.formatted(roomId, longBody)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'body')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(sendPath);
    }
}

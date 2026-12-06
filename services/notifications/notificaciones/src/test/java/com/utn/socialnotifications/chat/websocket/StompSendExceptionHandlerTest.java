package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.message.ContentRejectedException;
import com.utn.socialnotifications.chat.message.ContentRejection;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.message.thread.ReplyRejectedException;
import com.utn.socialnotifications.chat.message.thread.ReplyRejection;
import com.utn.socialnotifications.chat.websocket.dto.MessageBlockedFeedbackDTO;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;

class StompSendExceptionHandlerTest {

    private static final int RETRY_AFTER_SECONDS = 5;

    private static final String USER_ID = "11111111-1111-4111-8111-111111111111";

    private final SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);

    private final Principal user = () -> USER_ID;

    private final StompSendExceptionHandler handler = new StompSendExceptionHandler(messaging);

    @Test
    void aClosedRoomIsUnprocessable() {
        assertEquals("422 ROOM_CLOSED", handler.denied(new SendDeniedException(DenialReason.ROOM_CLOSED), user));
    }

    @Test
    void anyOtherDenialIsForbidden() {
        assertEquals("403 NOT_A_MEMBER", handler.denied(new SendDeniedException(DenialReason.NOT_A_MEMBER), user));
    }

    @Test
    void unsupportedContentIsUnprocessable() {
        String text = handler.rejected(new ContentRejectedException(ContentRejection.UNSUPPORTED_CONTENT), user);

        assertEquals("422 UNSUPPORTED_CONTENT", text);
    }

    @Test
    void blankContentIsABadRequest() {
        assertEquals("400 BLANK", handler.rejected(new ContentRejectedException(ContentRejection.BLANK), user));
    }

    @Test
    void anInvalidReplyIsABadRequest() {
        String text = handler.reply(new ReplyRejectedException(ReplyRejection.INVALID_REPLY), user);

        assertEquals("400 INVALID_REPLY", text);
    }

    @Test
    void aRateLimitGoesToTheErrorQueueAsTooManyRequests() throws Exception {
        assertEquals("429 RATE_LIMITED " + RETRY_AFTER_SECONDS,
                handler.rateLimited(new RateLimitedException(RETRY_AFTER_SECONDS), user));
        assertEquals("/queue/errors", destinationOf("rateLimited", RateLimitedException.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyRefusalAlsoSendsTheJsonProblemToTheProblemQueue() {
        handler.denied(new SendDeniedException(DenialReason.ROOM_CLOSED), user);

        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(messaging).convertAndSendToUser(eq(USER_ID), eq("/queue/problems"), body.capture());
        Map<String, Object> problem = (Map<String, Object>) body.getValue();
        assertEquals(422, problem.get("status"));
        assertEquals("NOTIFICATIONS_CHAT_ROOM_CLOSED", problem.get("code"));
        assertEquals("ROOM_CLOSED", problem.get("reason"));
        assertEquals("about:blank", problem.get("type"));
        assertNotNull(problem.get("timestamp"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aBlankMessageProblemNamesTheContentField() {
        handler.rejected(new ContentRejectedException(ContentRejection.BLANK), user);

        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(messaging).convertAndSendToUser(eq(USER_ID), eq("/queue/problems"), body.capture());
        Map<String, Object> problem = (Map<String, Object>) body.getValue();
        assertEquals("VALIDATION_ERROR", problem.get("code"));
        Map<String, Object> entry = ((List<Map<String, Object>>) problem.get("errors")).get(0);
        assertEquals("content", entry.get("field"));
        assertEquals("VALIDATION_REQUIRED", entry.get("code"));
    }

    @Test
    void withoutAPrincipalOnlyTheTextFrameIsSent() {
        assertEquals("400 BLANK", handler.rejected(new ContentRejectedException(ContentRejection.BLANK), null));
        verify(messaging, never()).convertAndSendToUser(anyString(), anyString(), any(Object.class));
    }

    @Test
    void aBlockedMessageGoesToTheChatFeedbackQueueWithOpaquePayload() throws Exception {
        UUID messageId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID channelId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID clientMessageId = UUID.fromString("55555555-5555-5555-5555-555555555555");

        MessageBlockedFeedbackDTO feedback = handler.blocked(
                new MessageBlockedException(messageId, channelId, clientMessageId));

        assertEquals(messageId, feedback.messageId());
        assertEquals(clientMessageId, feedback.clientMessageId());
        assertEquals(channelId, feedback.channelId());
        assertEquals("BLOCKED", feedback.deliveryStatus());
        assertEquals(MessageBlockedFeedbackDTO.STANDARD_DISPLAY_MESSAGE, feedback.displayMessage());
        assertNotNull(feedback.timestamp());
        assertEquals("NOTIFICATIONS_CHAT_MESSAGE_BLOCKED", feedback.code());
        assertEquals(Map.of("messageId", messageId.toString(), "channelId", channelId.toString(),
                "clientMessageId", clientMessageId.toString()), feedback.params());
        assertEquals("/queue/chat-feedback", destinationOf("blocked", MessageBlockedException.class));
    }

    @Test
    void aBlockedMessageWithoutCorrelationIdsStillProducesStandardFeedback() {
        UUID messageId = UUID.fromString("33333333-3333-3333-3333-333333333333");

        MessageBlockedFeedbackDTO feedback = handler.blocked(new MessageBlockedException(messageId));

        assertEquals(messageId, feedback.messageId());
        assertNull(feedback.clientMessageId());
        assertNull(feedback.channelId());
        assertEquals("BLOCKED", feedback.deliveryStatus());
        assertEquals(MessageBlockedFeedbackDTO.STANDARD_DISPLAY_MESSAGE, feedback.displayMessage());
        assertNotNull(feedback.timestamp());
        assertEquals(Map.of("messageId", messageId.toString()), feedback.params());
    }

    private static String destinationOf(final String methodName, final Class<?> parameter) throws Exception {
        Method method = parameter == MessageBlockedException.class
                ? StompSendExceptionHandler.class.getMethod(methodName, parameter)
                : StompSendExceptionHandler.class.getMethod(methodName, parameter, Principal.class);
        return method.getAnnotation(SendToUser.class).value()[0];
    }
}

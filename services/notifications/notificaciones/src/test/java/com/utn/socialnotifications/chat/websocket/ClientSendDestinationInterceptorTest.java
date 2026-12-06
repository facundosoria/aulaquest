package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class ClientSendDestinationInterceptorTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();

    private final ClientSendDestinationInterceptor interceptor = new ClientSendDestinationInterceptor();

    @Test
    void letsAClientSendToTheApplication() {
        Message<byte[]> send = frame(StompCommand.SEND, "/app/channels/" + CHANNEL_ID + "/send");

        assertSame(send, interceptor.preSend(send, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/topic/channels/00000000-0000-0000-0000-000000000001",
            "/topic/channels/00000000-0000-0000-0000-000000000001/events",
            "/queue/messages",
            "/user/00000000-0000-0000-0000-000000000001/queue/messages",
            "/user/queue/messages",
            "/app",
            "/application/x",
            "app/channels/x/send"})
    void refusesAClientSendThatDoesNotGoToTheApplication(final String destination) {
        Message<byte[]> send = frame(StompCommand.SEND, destination);

        assertThrows(MessagingException.class, () -> interceptor.preSend(send, null));
    }

    @Test
    void refusesASendWithoutADestination() {
        Message<byte[]> send = frame(StompCommand.SEND, null);

        assertThrows(MessagingException.class, () -> interceptor.preSend(send, null));
    }

    @Test
    void ignoresFramesThatAreNotSends() {
        Message<byte[]> subscribe = frame(StompCommand.SUBSCRIBE, "/topic/channels/" + CHANNEL_ID);

        assertSame(subscribe, interceptor.preSend(subscribe, null));
    }

    private Message<byte[]> frame(final StompCommand command, final String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setDestination(destination);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}

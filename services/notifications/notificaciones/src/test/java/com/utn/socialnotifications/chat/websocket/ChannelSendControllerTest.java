package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.MessagingException;

class ChannelSendControllerTest {

    private static final UUID CHANNEL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private static final int OVERSIZED_CHARS = 3000;

    private SendMessageUseCase useCase;
    private ChannelSendController controller;

    @BeforeEach
    void setUp() {
        useCase = mock(SendMessageUseCase.class);
        controller = new ChannelSendController(useCase);
    }

    @Test
    void aSendUsesTheSessionPrincipal() {
        controller.send(CHANNEL, () -> SENDER.toString(), new SendMessageRequest("hola"));

        ArgumentCaptor<SendMessageCommand> command = ArgumentCaptor.forClass(SendMessageCommand.class);
        verify(useCase).submit(command.capture());
        assertEquals(CHANNEL, command.getValue().channelId());
        assertEquals(SENDER, command.getValue().senderId());
        assertEquals("hola", command.getValue().content());
    }

    @Test
    void aMissingPrincipalIsForbidden() {
        MessagingException denied = assertThrows(MessagingException.class,
                () -> controller.send(CHANNEL, null, new SendMessageRequest("hola")));

        assertEquals("403", denied.getMessage());
        verifyNoInteractions(useCase);
    }

    @Test
    void aBodyPastFourKilobytesIsRefusedBeforeTheUseCase() {
        String oversized = "á".repeat(OVERSIZED_CHARS);

        MessagingException denied = assertThrows(MessagingException.class,
                () -> controller.send(CHANNEL, () -> SENDER.toString(), new SendMessageRequest(oversized)));

        assertEquals("413 PAYLOAD_TOO_LARGE", denied.getMessage());
        verifyNoInteractions(useCase);
    }
}

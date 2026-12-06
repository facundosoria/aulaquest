package com.utn.socialnotifications.chat.pin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The pin endpoints pass the caller and the message through. */
class ChatPinControllerTest {

    private final ChatPinService service = mock(ChatPinService.class);
    private final ChatPinController controller = new ChatPinController(service);
    private final UUID channel = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID message = UUID.randomUUID();
    private final PinnedMessagesResponse pins = new PinnedMessagesResponse(List.of());

    @Test
    void pinsListsAndUnpins() {
        when(service.pin(channel, message, user)).thenReturn(pins);
        when(service.pin(channel, null, user)).thenReturn(pins);
        when(service.list(channel, user)).thenReturn(pins);
        when(service.unpin(channel, message, user)).thenReturn(pins);

        assertThat(controller.pin(channel, user, new PinMessageRequest(message))).isSameAs(pins);
        assertThat(controller.pin(channel, user, null)).isSameAs(pins);
        assertThat(controller.list(channel, user)).isSameAs(pins);
        assertThat(controller.unpin(channel, message, user)).isSameAs(pins);
    }
}

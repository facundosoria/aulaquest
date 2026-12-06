package com.utn.socialnotifications.chat.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** A broadcast campaign is stored before its first message. */
class ChatBroadcastStoreTest {

    private final ChatBroadcastRepository campaigns = mock(ChatBroadcastRepository.class);
    private final ChatBroadcastMessageRepository messages = mock(ChatBroadcastMessageRepository.class);
    private final ChatBroadcastStore store = new ChatBroadcastStore(campaigns, messages);

    @Test
    void storesTheCampaignThenItsMessage() {
        final ChatBroadcast campaign = mock(ChatBroadcast.class);
        final ChatBroadcastMessage message = mock(ChatBroadcastMessage.class);

        store.create(campaign, message);

        final InOrder order = inOrder(campaigns, messages);
        order.verify(campaigns).save(campaign);
        order.verify(messages).save(message);
    }

    @Test
    void savesAMessageAsStored() {
        final ChatBroadcastMessage message = mock(ChatBroadcastMessage.class);
        when(messages.save(message)).thenReturn(message);

        assertThat(store.save(message)).isSameAs(message);
    }
}

package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class LivePresenceTest {

    private static final UUID ROOM = UUID.randomUUID();
    private static final UUID ANA = UUID.randomUUID();

    private final ChatPresence chatPresence = mock(ChatPresence.class);
    private final LivePresence presence = new LivePresence(chatPresence);

    @Test
    void somebodyInTheRoomIsViewingIt() {
        when(chatPresence.isPresent(ROOM, ANA)).thenReturn(true);

        assertThat(presence.isViewing(ANA, ROOM)).isTrue();
    }

    @Test
    void somebodyOutOfTheRoomIsNotViewingIt() {
        when(chatPresence.isPresent(ROOM, ANA)).thenReturn(false);

        assertThat(presence.isViewing(ANA, ROOM)).isFalse();
    }
}

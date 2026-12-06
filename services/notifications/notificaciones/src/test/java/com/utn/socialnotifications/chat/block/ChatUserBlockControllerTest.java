package com.utn.socialnotifications.chat.block;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Blocking, unblocking and listing the people the caller blocked. */
class ChatUserBlockControllerTest {

    private final ChatUserBlockService service = mock(ChatUserBlockService.class);
    private final ChatUserBlockController controller = new ChatUserBlockController(service);
    private final UUID me = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    void blocksListsAndUnblocks() {
        final ChatUserBlock block = new ChatUserBlock(UUID.randomUUID(), me, other,
                Instant.parse("2026-10-30T12:00:00Z"));
        when(service.block(me, other)).thenReturn(block);
        when(service.listBlocked(me)).thenReturn(List.of(block));

        assertThat(controller.block(me, other)).isNotNull();
        assertThat(controller.list(me)).hasSize(1);
        controller.unblock(me, other);

        verify(service).unblock(me, other);
    }
}

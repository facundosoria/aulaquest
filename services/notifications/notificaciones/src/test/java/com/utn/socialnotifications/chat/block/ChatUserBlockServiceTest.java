package com.utn.socialnotifications.chat.block;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.directory.UserNotFoundException;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatUserBlockServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-23T03:00:00Z");

    private ChatUserBlockRepository blocks;
    private RequestAudience audience;
    private ChatUserBlockService service;
    private final UUID ada = UUID.randomUUID();
    private final UUID bea = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        blocks = mock(ChatUserBlockRepository.class);
        audience = mock(RequestAudience.class);
        service = new ChatUserBlockService(blocks, audience, Clock.fixed(NOW, ZoneOffset.UTC));
        when(blocks.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void blockingCreatesAnActiveRow() {
        when(blocks.findByBlockerIdAndBlockedId(ada, bea)).thenReturn(Optional.empty());

        ChatUserBlock saved = service.block(ada, bea);

        assertEquals(ada, saved.getBlockerId());
        assertEquals(bea, saved.getBlockedId());
        assertTrue(saved.isActive());
        assertEquals(NOW, saved.getCreatedAt());
    }

    @Test
    void blockingAgainReactivatesTheSameRow() {
        ChatUserBlock existing = new ChatUserBlock(UUID.randomUUID(), ada, bea, NOW);
        existing.deactivate();
        when(blocks.findByBlockerIdAndBlockedId(ada, bea)).thenReturn(Optional.of(existing));

        ChatUserBlock saved = service.block(ada, bea);

        assertTrue(saved.isActive());
        verify(blocks).save(existing);
    }

    @Test
    void selfBlockIsRejected() {
        assertThrows(InvalidChatRequestException.class, () -> service.block(ada, ada));
        verify(blocks, never()).save(any());
    }

    @Test
    void blockingSomebodyOutsideTheDirectoryIsRejected() {
        org.mockito.Mockito.doThrow(new UserNotFoundException()).when(audience).requireListed(bea);
        assertThrows(UserNotFoundException.class, () -> service.block(ada, bea));
    }

    @Test
    void unblockingDeactivatesTheRow() {
        ChatUserBlock existing = new ChatUserBlock(UUID.randomUUID(), ada, bea, NOW);
        when(blocks.findByBlockerIdAndBlockedId(ada, bea)).thenReturn(Optional.of(existing));

        service.unblock(ada, bea);

        assertFalse(existing.isActive());
        verify(blocks).save(existing);
    }

    @Test
    void unblockingSomebodyWhoWasNotBlockedChangesNothing() {
        when(blocks.findByBlockerIdAndBlockedId(ada, bea)).thenReturn(Optional.empty());

        service.unblock(ada, bea);

        verify(blocks, never()).save(any());
    }
}
